//! 连续输入的上下文与混合简拼；词表仅为独立的小型反例。
use super::WordLearner;
use crate::{
    Engine,
    engine::Learner,
    sentence::{Context, LanguageModel},
};
use qingjian_dictionary::Dictionary;

const WORDS: &str = "修理\txiu li\t100\n机器\tji qi\t100\n极其\tji qi\t200\n需要\txu yao\t100\n检查\tjian cha\t100\n我\two\t100\n很好\then hao\t100\n很\then\t100\n好\thao\t100\n温\twen\t1000\n我能\two neng\t100\n喝\the\t100\n咖啡\tka fei\t100\n";

struct ContextModel;
impl LanguageModel for ContextModel {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        Some(match (previous, word) {
            (Some("修理"), "机器") | (Some("我能"), "喝") | (Some("喝"), "咖啡") => -0.1,
            (None, "极其") => -0.1,
            (None, "机器") => -8.0,
            _ => -3.0,
        })
    }
}
fn engine() -> Engine {
    Engine::new(Dictionary::parse(WORDS).unwrap()).with_language_model(Box::new(ContextModel))
}
fn pick(engine: &mut Engine, input: &str, word: &str) {
    engine.set_input(input);
    let candidate = engine
        .query()
        .unwrap()
        .candidates
        .items
        .into_iter()
        .find(|c| c.text == word)
        .unwrap();
    engine.commit(&candidate);
}

#[test]
fn sentence_uses_committed_prefix_and_breaks_at_punctuation() {
    let mut engine = engine();
    pick(&mut engine, "xiuli", "修理");
    engine.set_input("jiqixuyaojiancha");
    assert_eq!(
        engine.query().unwrap().candidates.items[0].text,
        "机器需要检查"
    );
    engine.clear();
    engine.note_passthrough('\n');
    engine.set_input("jiqixuyaojiancha");
    assert_eq!(
        engine.query().unwrap().candidates.items[0].text,
        "极其需要检查"
    );
}

#[test]
fn learned_context_is_used_for_sentence_after_separate_commit() {
    let mut learner = WordLearner::default();
    // 同样多的机器／极其历史，区别只在前文，不能靠全局热度蒙对。
    for _ in 0..3 {
        learner.record_transition(Context::after("修理"), "机器", 2);
        learner.record_transition(Context::START, "极其", 2);
    }
    let mut engine = Engine::new(Dictionary::parse(WORDS).unwrap()).with_learner(Box::new(learner));
    pick(&mut engine, "xiuli", "修理");
    engine.set_input("jiqixuyaojiancha");
    assert_eq!(
        engine.query().unwrap().candidates.items[0].text,
        "机器需要检查"
    );
    engine.clear();
    engine.note_passthrough('\n');
    engine.set_input("jiqixuyaojiancha");
    assert_eq!(
        engine.query().unwrap().candidates.items[0].text,
        "极其需要检查"
    );
}

#[test]
fn mixed_abbreviation_considers_alternative_initial_boundary() {
    struct AbbreviationModel;
    impl LanguageModel for AbbreviationModel {
        fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
            Some(
                if matches!(
                    (previous, word),
                    (None, "在") | (Some("在"), "喝") | (Some("喝"), "咖啡")
                ) {
                    -0.1
                } else {
                    -8.0
                },
            )
        }
    }
    let mut engine = Engine::new(
        Dictionary::parse("在\tzai\t100\n这\tzhe\t1000\n喝\the\t100\n咖啡\tka fei\t100\n").unwrap(),
    )
    .with_language_model(Box::new(AbbreviationModel));
    engine.set_input("zhkafei");
    assert_eq!(engine.query().unwrap().candidates.items[0].text, "在喝咖啡");
}

#[test]
fn contextual_abbreviation_word_survives_frequency_shortlist() {
    let mut data = String::from("去\tqu\t10000\n北京\tbei jing\t20\n");
    for n in 0..24 {
        data.push_str(&format!(
            "{}\tbao jian\t1000\n",
            char::from_u32(0x4e00 + n).unwrap()
        ));
    }
    struct DestinationModel;
    impl LanguageModel for DestinationModel {
        fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
            Some(if previous == Some("去") && word == "北京" {
                -0.1
            } else {
                -10.0
            })
        }
    }
    let mut engine = Engine::new(Dictionary::parse(&data).unwrap())
        .with_language_model(Box::new(DestinationModel));
    engine.set_input("qubj");
    assert_eq!(engine.query().unwrap().candidates.items[0].text, "去北京");
}

#[test]
fn fifth_abbreviated_sentence_can_be_committed_with_its_word_history() {
    let mut engine = Engine::new(Dictionary::parse(
        "一起\tyi qi\t1000\n学习\txue xi\t1000\n画\thua\t1000\n话\thua\t900\n花\thua\t800\n化\thua\t700\n华\thua\t600\n"
    ).unwrap()).with_learner(Box::new(WordLearner::default()));
    engine.set_input("yqxxh");
    let query = engine.query().unwrap();
    let complete: Vec<_> = query
        .candidates
        .items
        .iter()
        .filter(|c| c.kind == crate::CandidateKind::Sentence)
        .collect();
    assert_eq!(complete.len(), 5);
    let last = complete[4];
    let words = engine.sentence_words(last).unwrap();
    assert_eq!(words.len(), 3);
    assert_eq!(engine.commit(last), last.text);
    assert!(engine.composition().is_empty());
    assert!(
        engine
            .learner()
            .user_ngram()
            .unwrap()
            .pair(Some("学习"), &words[2].text)
            > 0
    );
}
