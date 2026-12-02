//! 真机反馈的原词与长句回放，区分拼音解析失败和英文模式无词匹配。
use super::session;
use serde_json::json;

#[test]
fn explicit_editor_preference_can_reset_to_chinese_without_committing_old_input() {
    let mut s = session();
    s.step("english", "").unwrap();
    s.step("input", "hello").unwrap();
    let frame = s.step("reset", "chinese").unwrap();
    assert_eq!(frame["english"], false);
    assert_eq!(frame["commit"], "");
    assert_eq!(
        s.step("input", "jingdong").unwrap()["candidates"][0]["text"],
        "京东"
    );
}

#[test]
fn switching_unmatched_english_back_to_chinese_keeps_the_composition() {
    let mut session = session();
    for (input, expected) in [
        ("jingdong", "京东"),
        ("shenmoyisi", "什么意思"),
        ("baqianli", "八千里"),
        ("wanshang", "晚上"),
        ("wanshangwomenyiqichifan", "晚上我们一起吃饭"),
    ] {
        session.step("english", "").unwrap();
        let english = session.step("input", input).unwrap();
        assert!(english["candidates"].as_array().unwrap().is_empty());
        let chinese = session.step("english", "").unwrap();
        assert_eq!(chinese["commit"], "", "切回中文不能提前提交无匹配字母");
        assert_eq!(chinese["input"], input);
        assert_eq!(chinese["candidates"][0]["text"], expected);
        assert_eq!(session.step("space", "").unwrap()["commit"], expected);
    }
}

#[test]
fn editor_reset_keeps_explicit_english_mode_and_recovery_keeps_raw_pinyin() {
    let mut s = session();
    s.step("english", "").unwrap();
    s.step("input", "hello").unwrap();
    s.step("reset", "").unwrap();
    s.step("configure", r#"{"learning":false,"mixed":true}"#)
        .unwrap();
    let english = s.step("input", "jingdong").unwrap();
    assert_eq!(english["english"], true);
    assert!(english["candidates"].as_array().unwrap().is_empty());
    let recovered = s.step("english", "").unwrap();
    assert_eq!(recovered["commit"], "");
    assert_eq!(recovered["input"], "jingdong");
    assert!(
        recovered["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .any(|c| c["text"] == "京东")
    );
}

#[test]
fn switching_a_matched_english_word_still_commits_raw_text() {
    let mut session = session();
    session.step("english", "").unwrap();
    let english = session.step("input", "hello").unwrap();
    assert!(!english["candidates"].as_array().unwrap().is_empty());
    assert_eq!(session.step("english", "").unwrap()["commit"], "hello");
}

#[test]
fn common_spoken_spelling_works_inside_phrases_without_rewriting_other_mo_words() {
    let mut s = session();
    for (keys, expected) in [
        ("shenmo", "什么"),
        ("shenmoyisi", "什么意思"),
        ("shenmoyangzi", "什么样子"),
        ("nizaizuoshenmo", "你在做什么"),
        ("shenmeyisi", "什么意思"),
        ("shuimo", "水墨"),
        ("mofang", "模仿"),
    ] {
        s.step("reset", "").unwrap();
        let frame = s.step("input", keys).unwrap();
        let words: Vec<_> = frame["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .take(5)
            .map(|c| &c["text"])
            .collect();
        assert!(
            words.iter().any(|word| **word == expected),
            "{keys}: {words:?}"
        );
    }
}

#[test]
fn offline_recognition_phrase_survives_inside_a_long_conditional_sentence() {
    let mut s = session();
    let frame = s
        .step(
            "input",
            "ruguojiqibunenglixianshibiejiuxuyaolianjiehulianwang",
        )
        .unwrap();
    let words: Vec<_> = frame["candidates"]
        .as_array()
        .unwrap()
        .iter()
        .take(5)
        .map(|c| &c["text"])
        .collect();
    assert!(
        words
            .iter()
            .any(|word| **word == "如果机器不能离线识别就需要连接互联网"),
        "{words:?}"
    );
}

#[test]
fn records_phone_feedback_candidates_in_both_modes() {
    let mut session = session();
    let mut rows = Vec::new();
    for english in [false, true] {
        if english {
            session.step("english", "").unwrap();
        }
        for input in [
            "baqianli",
            "wanshang",
            "wanshangwomenyiqichifan",
            "mingtianzaoshangjiudianjian",
            "baqianliluyunheyue",
            "wozhengzaikaifayigeanzhuoyingyong",
            "wanshang;",
        ] {
            session.step("reset", "").unwrap();
            let mut steps = Vec::new();
            for character in input.chars() {
                let frame = session.step("input", &character.to_string()).unwrap();
                steps.push(json!({"input":frame["input"],"marked":frame["marked"],
                    "count":frame["candidates"].as_array().unwrap().len(),
                    "top":frame["candidates"][0],"ms":frame["elapsedMs"]}));
            }
            rows.push(json!({"english":english,"input":input,"steps":steps}));
        }
    }
    let output = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../../output/android/phone-feedback-r5");
    std::fs::create_dir_all(&output).unwrap();
    std::fs::write(
        output.join("candidate-baseline.json"),
        serde_json::to_vec_pretty(&rows).unwrap(),
    )
    .unwrap();
}
