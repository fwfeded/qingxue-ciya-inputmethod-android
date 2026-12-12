/// 整句转换的打分来源：词级语言模型。实现放兄弟 crate（`qingjian-lm`），Core 只认这个 trait。
pub trait LanguageModel: Send {
    /// 长简拼有更多同声母歧义，调用方可选用单独校准的转移分。默认与全拼一致。
    fn abbreviated_log_prob(&self, context: super::Context<'_>, word: &str) -> Option<f64> {
        self.log_prob(context.previous, word)
    }

    /// 仅供已选入前几条的长简拼整句比较，不干预词图搜索，不挤掉其他读法。
    fn abbreviated_path_bonus(&self, _words: &[super::SentenceWord]) -> f64 {
        0.0
    }

    /// 长简拼整句的末词偏好（log 分）。缺少句末证据的模型返回中性值。
    fn abbreviated_ending_score(&self, _word: &str) -> f64 {
        0.0
    }

    /// `log P(word | previous)`；`previous` 为 `None` 表示句首。模型不认识 `word` 时返回 `None`，
    /// 由 Core 用词库词频兜底。
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64>;
}

/// 没接语言模型：一律兜底，整句转换退化为一元词频。
#[derive(Debug, Default, Clone, Copy)]
pub struct NoLanguageModel;

impl LanguageModel for NoLanguageModel {
    fn log_prob(&self, _previous: Option<&str>, _word: &str) -> Option<f64> {
        None
    }
}
