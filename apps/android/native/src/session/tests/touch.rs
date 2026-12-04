//! 验证真实词库中触点备选的排名、释义、原样上屏和跨编辑状态。
use super::{Session, session};
use serde_json::Value;

fn near_n(session: &mut Session) -> Value {
    session.step("touch-letter", "nm").unwrap();
    session.step("input", "ama").unwrap()
}

fn rank(frame: &Value, word: &str) -> Option<usize> {
    frame["candidates"]
        .as_array()
        .unwrap()
        .iter()
        .position(|c| c["text"] == word)
}

#[test]
fn reference_translation_validates_current_candidate_before_learning_and_commit() {
    let mut s = session();
    let f = s.step("input", "nihao").unwrap();
    let i = rank(&f, "你好").unwrap();
    for wrong in [
        serde_json::json!([i, "ni", "你好", "greetings"]),
        serde_json::json!([i, "nihao", "拟好", "greetings"]),
    ] {
        let result = s.step("reference-translate", &wrong.to_string()).unwrap();
        assert_eq!(result["commit"], "");
        assert_eq!(result["input"], "nihao");
    }
    let valid = serde_json::json!([i, "nihao", "你好", "greetings"]);
    let result = s.step("reference-translate", &valid.to_string()).unwrap();
    assert_eq!(result["commit"], "greetings");
    assert_eq!(result["input"], "");
}

#[test]
fn boundary_keeps_literal_first_and_supplies_the_neighbor_words_own_gloss() {
    let mut session = session();
    let literal = session.step("input", "nama").unwrap();
    session.step("cancel", "").unwrap();
    let frame = near_n(&mut session);
    assert_eq!(frame["input"], "nama");
    assert_eq!(frame["preedit"], "nama");
    assert_eq!(frame["candidates"][0], literal["candidates"][0]);
    let mom = rank(&frame, "妈妈").expect("edge touch should offer mom");
    assert!(mom < 5, "rank {mom}");
    assert!(rank(&literal, "妈妈").is_none_or(|center| center > mom));
    assert!(
        frame["candidates"][mom]["gloss"]
            .as_str()
            .unwrap()
            .contains("mom")
    );
    let selected = session.step("select", &mom.to_string()).unwrap();
    assert_eq!(selected["commit"], "妈妈");
    assert_eq!(selected["input"], "");
    let next = session.step("input", "nihao").unwrap();
    assert_eq!(next["candidates"][0]["text"], "你好");
    assert!(
        next["candidates"][0]["gloss"]
            .as_str()
            .unwrap()
            .contains("hello")
    );
    session.step("cancel", "").unwrap();
    let frame = near_n(&mut session);
    let index = rank(&frame, "妈妈").unwrap();
    let sense = &frame["candidates"][index]["senses"][0];
    let selected = session.step("translate", &format!("{index}:0")).unwrap();
    assert_eq!(selected["commit"], *sense);
    assert_eq!(selected["input"], "");
}

#[test]
fn deleted_and_committed_touch_positions_do_not_carry_into_new_input() {
    let mut session = session();
    let literal = session.step("input", "nama").unwrap()["candidates"].clone();
    session.step("cancel", "").unwrap();
    session.step("touch-letter", "nm").unwrap();
    session.step("delete", "").unwrap();
    assert_eq!(
        session.step("input", "nama").unwrap()["candidates"],
        literal
    );
    session.step("cancel", "").unwrap();
    near_n(&mut session);
    assert_eq!(session.step("raw", "").unwrap()["commit"], "nama");
    assert_eq!(
        session.step("input", "nama").unwrap()["candidates"],
        literal
    );
    session.step("cancel", "").unwrap();
    session.step("english", "").unwrap();
    near_n(&mut session);
    assert_eq!(session.step("raw", "").unwrap()["commit"], "nama");
    session.step("english", "").unwrap();
    session.step("configure", r#"{"scheme":"xiaohe"}"#).unwrap();
    let plain = session.step("input", "nama").unwrap();
    session.step("cancel", "").unwrap();
    let near = near_n(&mut session);
    assert_eq!(near["candidates"], plain["candidates"]);
}

#[test]
fn short_syllables_keep_the_literal_first_and_show_the_neighbor_on_the_first_page() {
    let mut session = session();
    let center = session.step("input", "mi").unwrap();
    session.step("cancel", "").unwrap();
    session.step("touch-letter", "mn").unwrap();
    let edge = session.step("input", "i").unwrap();
    assert_eq!(edge["candidates"][0], center["candidates"][0]);
    assert!(rank(&edge, "你").is_some_and(|i| i < 5));
    assert_eq!(session.step("raw", "").unwrap()["commit"], "mi");
}
