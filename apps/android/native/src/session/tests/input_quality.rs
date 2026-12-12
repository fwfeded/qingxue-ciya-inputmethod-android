//! 输入质量基线中的歧义切分与重复键回归，使用真实随包数据。
use super::session;

#[test]
fn alternative_full_syllable_boundaries_reach_sentence_candidates() {
    let mut session = session();
    for (keys, expected) in [
        (
            "qingbazhesangewenjianyiqifaguolai",
            "请把这三个文件一起发过来",
        ),
        ("ninengbangwonayixiama", "你能帮我拿一下吗"),
    ] {
        session.step("reset", "").unwrap();
        let frame = session.step("input", keys).unwrap();
        assert!(
            frame["candidates"]
                .as_array()
                .unwrap()
                .iter()
                .take(5)
                .any(|c| c["text"] == expected),
            "{keys}: {frame}"
        );
        let index = frame["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .position(|c| c["text"] == expected)
            .unwrap();
        let committed = session.step("select", &index.to_string()).unwrap();
        assert_eq!(committed["commit"], expected);
        assert_eq!(committed["input"], "");
    }
}

#[test]
fn abbreviation_reranking_preserves_alternative_intents() {
    let mut session = session();
    let frame = session.step("input", "wgxdt").unwrap();
    let items = frame["candidates"].as_array().unwrap();
    assert_eq!(items[0]["text"], "我刚下地铁");
    let other = items
        .iter()
        .take(5)
        .position(|c| c["text"] == "我更新动态")
        .expect("另一种完整意思仍应可直接选择");
    let commit = session.step("select", &other.to_string()).unwrap();
    assert_eq!(commit["commit"], "我更新动态");
    assert_eq!(commit["input"], "");
    for keys in ["nicgfanlm", "ncgflm"] {
        session.step("reset", "").unwrap();
        let frame = session.step("input", keys).unwrap();
        assert!(
            frame["candidates"]
                .as_array()
                .unwrap()
                .iter()
                .take(5)
                .any(|c| c["text"] == "你吃过饭了吗"),
            "{keys}"
        );
    }
}

#[test]
fn duplicated_tail_key_offers_complete_sentence_without_consuming_next_input() {
    let mut session = session();
    let frame = session.step("input", "zhegewentixuyaojiejuee").unwrap();
    assert!(
        frame["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .take(5)
            .any(|c| c["text"] == "这个问题需要解决"),
        "{frame}"
    );
    let index = frame["candidates"]
        .as_array()
        .unwrap()
        .iter()
        .position(|c| c["text"] == "这个问题需要解决")
        .unwrap();
    let committed = session.step("select", &index.to_string()).unwrap();
    assert_eq!(committed["commit"], "这个问题需要解决");
    assert_eq!(committed["input"], "");
    assert_eq!(
        session.step("input", "nihao").unwrap()["candidates"][0]["text"],
        "你好"
    );
}

#[test]
fn mobile_vocabulary_has_exact_candidates_and_glosses() {
    let mut s = session();
    for (keys, word) in [
        ("yuandaima", "源代码"),
        ("shouhuodizhi", "收货地址"),
        ("kuaidigui", "快递柜"),
        ("lixianyuyin", "离线语音"),
    ] {
        s.step("reset", "").unwrap();
        let frame = s.step("input", keys).unwrap();
        let item = frame["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .take(5)
            .find(|c| c["text"] == word)
            .unwrap_or_else(|| panic!("{word}: {frame}"));
        assert!(!item["gloss"].as_str().unwrap().is_empty(), "{word}");
    }
}

#[test]
fn repeated_key_correction_preserves_english_and_explicit_syllables() {
    let mut s = session();
    for keys in ["coffee", "agree", "nihao'e", "xiexie'en"] {
        s.step("reset", "").unwrap();
        let frame = s.step("input", keys).unwrap();
        if !keys.contains('\'') {
            assert!(
                frame["candidates"]
                    .as_array()
                    .unwrap()
                    .iter()
                    .any(|c| c["text"] == keys),
                "{keys}"
            );
        }
        assert_eq!(frame["input"], keys);
        assert_eq!(s.step("raw", "").unwrap()["commit"], keys);
    }
}

#[test]
fn mobile_glosses_survive_learning_language_toggle() {
    let mut s = session();
    s.step("configure", r#"{"learningLanguage":"off"}"#)
        .unwrap();
    s.step("configure", r#"{"learningLanguage":"en"}"#).unwrap();
    let frame = s.step("input", "shouhuodizhi").unwrap();
    let item = frame["candidates"]
        .as_array()
        .unwrap()
        .iter()
        .find(|c| c["text"] == "收货地址")
        .unwrap();
    assert_eq!(item["gloss"], "shipping address");
}

#[test]
fn confirmed_middle_word_alternative_is_learned_and_survives_reopen() {
    let root = std::env::temp_dir().join(format!(
        "qingxue-quality-{}-{}",
        std::process::id(),
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos()
    ));
    assert!(!root.exists());
    std::fs::create_dir_all(&root).unwrap();
    let settings =
        serde_json::json!({"directory":root,"learning":true,"habitLearning":true}).to_string();
    let mut s = session();
    s.step("configure", &settings).unwrap();
    for _ in 0..3 {
        s.step("reset", "").unwrap();
        let frame = s.step("input", "ninengbangwonayixiama").unwrap();
        let index = frame["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .position(|c| c["text"] == "你能帮我拿一下吗")
            .unwrap();
        s.step("select", &index.to_string()).unwrap();
    }
    drop(s);
    let mut s = session();
    s.step("configure", &settings).unwrap();
    assert_eq!(
        s.step("input", "ninengbangwonayixiama").unwrap()["candidates"][0]["text"],
        "你能帮我拿一下吗"
    );
    drop(s);
    assert_eq!(
        root.canonicalize().unwrap().parent().unwrap(),
        std::env::temp_dir().canonicalize().unwrap()
    );
    std::fs::remove_dir_all(root).unwrap();
}

#[test]
fn mobile_vocabulary_rows_have_unique_words_complete_readings_and_short_glosses() {
    let source = include_str!("../../../../../../assets/mobile/mobile-common.tsv");
    let mut seen = std::collections::HashSet::new();
    for line in source
        .lines()
        .filter(|line| !line.starts_with('#') && !line.is_empty())
    {
        let fields: Vec<&str> = line.split('\t').collect();
        assert_eq!(fields.len(), 4, "{line}");
        assert!(seen.insert(fields[0]), "重复词：{line}");
        let syllables: Vec<_> = fields[1].split_whitespace().collect();
        assert_eq!(fields[0].chars().count(), syllables.len(), "{line}");
        for syllable in syllables {
            assert!(
                qingjian_core::correction::complete_segmentation(syllable).is_some(),
                "{line}"
            );
        }
        assert_eq!(fields[2], "800");
        assert!(fields[3].is_ascii() && fields[3].len() < 80, "{line}");
    }
}
