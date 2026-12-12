//! 检查长简拼目标有无可用切分和原始词图路径。仅读取固定回放结果与公开资产。
//! 静态诊断不含纠错、模糊音、个人词库和学习加分，不能当作线上错误原因的唯一解释。
use qingjian_core::{
    parser,
    sentence::{self, LanguageModel, Personal, SpanCache},
};
use qingjian_dictionary::{Dictionary, SyllablePattern};
use qingjian_lm::BigramModel;
use serde_json::Value;
use std::{collections::BTreeMap, fs, path::Path};

#[path = "../src/session/vocabulary.rs"]
mod vocabulary;

/// 分别检查完整词库、实际进入词图的候选能否组成预期汉字。支持一段读音对应多字词。
fn has_path(
    n: usize,
    expected: &str,
    mut contains: impl FnMut(std::ops::Range<usize>, &str) -> bool,
) -> bool {
    let mut offsets: Vec<_> = expected.char_indices().map(|(i, _)| i).collect();
    if n != offsets.len() {
        return false;
    }
    offsets.push(expected.len());
    let mut reached = vec![false; n + 1];
    reached[0] = true;
    for start in 0..n {
        if !reached[start] {
            continue;
        }
        for end in start + 1..=n.min(start + sentence::MAX_WORD_SYLLABLES) {
            if reached[end] {
                continue;
            }
            let target = &expected[offsets[start]..offsets[end]];
            reached[end] = contains(start..end, target);
        }
    }
    reached[n]
}

fn reachable(dict: &Dictionary, patterns: &[SyllablePattern<'_>], expected: &str) -> bool {
    has_path(patterns.len(), expected, |span, target| {
        dict.lookup_exact(&patterns[span])
            .iter()
            .any(|entry| entry.text == target)
    })
}

fn diagnose(
    dict: &Dictionary,
    lm: &dyn LanguageModel,
    cache: &mut SpanCache,
    keys: &str,
    expected: &str,
) -> &'static str {
    let Ok(segments) = parser::segment(keys) else {
        return "invalid";
    };
    let mut stage = "length";
    for segment in segments {
        let patterns = segment.patterns();
        if patterns.len() != expected.chars().count() {
            continue;
        }
        if stage == "length" {
            stage = "reading";
        }
        if !reachable(dict, &patterns, expected) {
            continue;
        }
        if stage == "reading" {
            stage = "pruned";
        }
        let positions = patterns.into_iter().map(|p| vec![p]).collect::<Vec<_>>();
        // 让缓存只反映这一次切分。前一次命中或从未搜索的格子不能计为可用候选。
        cache.clear();
        let paths = sentence::convert_paths(
            &[dict],
            &positions,
            false,
            5,
            lm,
            Personal::NONE,
            |_| 0,
            |_, _| 0.0,
            cache,
        );
        if paths
            .iter()
            .any(|path| path.text == expected && !path.has_placeholder())
        {
            return "other_path";
        }
        if has_path(positions.len(), expected, |span, target| {
            cache
                .get_or_insert_with(SpanCache::key(&positions[span]), Vec::new)
                .iter()
                .any(|word| word.text == target)
        }) {
            stage = "search";
        }
    }
    stage
}

fn main() {
    let args: Vec<_> = std::env::args_os().collect();
    assert_eq!(
        args.len(),
        4,
        "diagnose_abbreviations ASSETS REPLAY_JSON OUTPUT_JSON"
    );
    let root = Path::new(&args[1]);
    let data: Value = serde_json::from_slice(&fs::read(&args[2]).unwrap()).unwrap();
    let dict = Dictionary::parse(&vocabulary::sources(root).unwrap().0).unwrap();
    let lm = BigramModel::from_path(&root.join("lm.qj"))
        .unwrap()
        .conversational();
    let mut cache = SpanCache::default();
    let mut grouped: BTreeMap<&str, Vec<&str>> = BTreeMap::new();
    for row in data["cases"].as_array().unwrap() {
        if !matches!(
            row["category"].as_str(),
            Some("mixed" | "initials" | "abbreviation" | "new-abbreviation")
        ) {
            continue;
        }
        let [answer] = row["expected"].as_array().unwrap().as_slice() else {
            panic!("需要单一目标答案");
        };
        let text = answer.as_str().unwrap();
        let top = row["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .take(5)
            .position(|c| c["text"] == text);
        let label = match top {
            Some(0) => "first",
            Some(_) => "rest_of_five",
            None => diagnose(&dict, &lm, &mut cache, row["keys"].as_str().unwrap(), text),
        };
        grouped
            .entry(label)
            .or_default()
            .push(row["id"].as_str().unwrap());
    }
    assert!(!grouped.is_empty(), "没有找到简拼样本");
    for (key, ids) in &grouped {
        println!("{key} {}", ids.len());
    }
    fs::write(&args[3], serde_json::to_vec_pretty(&grouped).unwrap()).unwrap();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn phrase_may_need_both_a_multicharacter_word_and_a_single_character() {
        let dict = Dictionary::parse("行李\txing li\t5\n箱\txiang\t2\n行\thang\t5\n").unwrap();
        assert!(reachable(
            &dict,
            &["x", "l", "x"].map(SyllablePattern::prefix),
            "行李箱"
        ));
        assert!(!reachable(
            &dict,
            &["h", "l", "x"].map(SyllablePattern::prefix),
            "行李箱"
        ));
        assert!(!reachable(
            &dict,
            &["x", "l", "x"].map(SyllablePattern::prefix),
            "行李架"
        ));
    }

    #[test]
    fn distinguish_word_pruning_from_sentence_ranking() {
        let dict = Dictionary::parse("一\tyi\t10\n以\tyi\t9\n已\tyi\t8\n意\tyi\t7\n衣\tyi\t6\n移\tyi\t5\n义\tyi\t1\n气\tqi\t8\n").unwrap();
        let mut cache = SpanCache::default();
        let mut stage = |answer| {
            diagnose(
                &dict,
                &qingjian_core::sentence::NoLanguageModel,
                &mut cache,
                "yi'qi",
                answer,
            )
        };
        assert_eq!(stage("义气"), "pruned");
        assert_eq!(stage("移气"), "search");
    }

    #[test]
    fn classify_a_missed_word_by_the_last_successful_stage() {
        let dict = Dictionary::parse("天\ttian\t1\n气\tqi\t1\n").unwrap();
        let mut cache = SpanCache::default();
        let mut stage = |keys, answer| {
            diagnose(
                &dict,
                &qingjian_core::sentence::NoLanguageModel,
                &mut cache,
                keys,
                answer,
            )
        };
        assert_eq!(stage("tq", "天气好"), "length");
        assert_eq!(stage("tq", "提取"), "reading");
        assert_eq!(stage("tq", "天气"), "other_path");
    }
}
