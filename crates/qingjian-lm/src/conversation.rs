//! 手机聊天中长简拼的歧义消解。沿用同一份词级概率表，不保存输入，也不引入整句答案。
mod pairs;
use super::BigramModel;
use pairs::Pairs;
use qingjian_core::sentence::LanguageModel;

struct Conversation(BigramModel, Pairs);

impl BigramModel {
    /// 只在长简拼搜索时使用口语先验，普通词、全拼和其它平台的模型仍使用原始概率。
    pub fn conversational(self) -> impl LanguageModel {
        let pairs = Pairs::new(&self);
        Conversation(self, pairs)
    }
}

impl LanguageModel for Conversation {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        self.0.log_prob(previous, word)
    }

    fn abbreviated_log_prob(
        &self,
        context: qingjian_core::sentence::Context<'_>,
        word: &str,
    ) -> Option<f64> {
        let previous = context.previous;
        let transition = self.0.probabilities(previous, word)?;
        let base = transition.probability.ln();
        let mut link = self.1.bonus(transition.previous, transition.word);
        // “已经”等副词隔开宾语与动作时，允许沿用原搭配。只在本次输入里
        // 向前看一个词，只取较强的一条证据，避免叠加很多相似线索。
        if let (Some(before), Some(via)) = (context.earlier, previous) {
            if matches!(
                via,
                "已经"
                    | "刚刚"
                    | "正在"
                    | "还没"
                    | "还没有"
                    | "刚"
                    | "已"
                    | "全部"
                    | "都"
                    | "全"
            ) {
                link = link.max(self.1.bonus(self.0.word_id(before), transition.word));
            } else if matches!(via, "发" | "传" | "发给" | "给")
                && matches!(word, "我" | "你" | "他" | "她" | "我们" | "他们")
                && let Some(action) = transition.previous
            {
                link = link.max(self.1.bonus(self.0.word_id(before), action));
            }
        }
        // 相对于孤立词，前文使它更可能出现多少？限制稀疏计数对罕见组合的影响。
        let evidence = match previous {
            Some(_) => (base - transition.prior.ln()).clamp(-1.61, 3.0) * 0.25,
            None => 0.0,
        };
        let person = word.starts_with(['你', '我', '请', '他', '她', '咱']);
        let context = match previous {
            None if person || opening(word) => 2.0,
            // 保留“周几”的路径，权重低于普通口语开头。后面确实出现
            // 时段时再依据搭配排序，避免抢走“中午”等同声母读法。
            None if matches!(
                word,
                "周一" | "周二" | "周三" | "周四" | "周五" | "周六" | "周日" | "周天"
            ) =>
            {
                1.0
            }
            Some(_) if temporal(word) => 1.0,
            _ => 0.0,
        };
        // 一个很长的专名只需一次转移，容易压过多个常用词。数量短语和带人称的
        // 口语组合例外。单位和数字既可能分成两词，也可能已经收作一个词。
        let shape = if measure(previous, word) {
            2.7
        } else if !person && word.chars().nth(2).is_some() {
            -1.0
        } else {
            0.0
        };
        // 每次转移的小额成本抑制过度切分。保持对数概率非正，供个人 n-gram 插值。
        Some((base + evidence + context + shape + link - 0.25).min(0.0))
    }

    fn abbreviated_path_bonus(&self, words: &[qingjian_core::sentence::SentenceWord]) -> f64 {
        // 人称主语后接短副词，只在最终备选里补偿一次。过早加分会让
        // 大量“我刚…”的分支填满束宽，从而丢掉“我更新…”等完整意思。
        let temporal = words.windows(2).any(|pair| {
            matches!(
                pair[0].text.as_str(),
                "我" | "你"
                    | "您"
                    | "他"
                    | "她"
                    | "我们"
                    | "你们"
                    | "他们"
                    | "她们"
                    | "大家"
                    | "咱们"
            ) && matches!(
                pair[1].text.as_str(),
                "刚" | "正" | "才" | "已" | "还" | "先" | "又" | "再"
            )
        });
        if temporal { 1.4 } else { 0.0 }
    }

    fn abbreviated_ending_score(&self, word: &str) -> f64 {
        // 只在整句尾部评估。句中常用的连接成分并不一定是合理的句末。
        let ending = match word.chars().next_back() {
            Some(
                '就' | '很' | '也' | '又' | '还' | '再' | '都' | '更' | '被' | '把' | '但' | '将'
                | '让',
            ) => -1.25,
            Some('吗' | '呢' | '吧' | '嘛' | '了' | '啦' | '呗' | '啊' | '呀') => 0.5,
            _ => 0.0,
        };
        self.0.abbreviated_ending_score(word) * 1.5 + ending
    }
}

fn opening(word: &str) -> bool {
    word.ends_with('我')
        || matches!(
            word,
            "如果"
                | "麻烦"
                | "好的"
                | "今天"
                | "昨天"
                | "明天"
                | "今晚"
                | "周末"
                | "现在"
                | "大家"
                | "下班"
                | "谢谢"
                | "可以"
                | "不好意思"
                | "帮忙"
                | "刚才"
                | "能不能"
                | "是不是"
                | "有没有"
                | "这个"
                | "那个"
                | "最近"
                | "一会儿"
                | "到家"
                | "记得"
        )
}

fn temporal(word: &str) -> bool {
    matches!(
        word,
        "今天"
            | "昨天"
            | "明天"
            | "后天"
            | "今晚"
            | "明晚"
            | "早上"
            | "上午"
            | "下午"
            | "晚上"
            | "周末"
            | "下周"
            | "现在"
            | "刚才"
            | "刚刚"
            | "正在"
            | "已经"
            | "马上"
            | "一会儿"
            | "最近"
            | "暂时"
            | "立刻"
            | "平时"
            | "经常"
            | "偶尔"
            | "每天"
            | "从前"
            | "待会儿"
            | "等一下"
            | "等会"
            | "目前"
            | "今年"
            | "明年"
            | "去年"
    )
}

fn measure(previous: Option<&str>, word: &str) -> bool {
    if !word.ends_with(['钟', '时', '里', '米', '月', '钱', '斤', '升']) {
        return false;
    }
    [
        "分钟", "小时", "秒钟", "公里", "千米", "点钟", "个月", "块钱", "公斤", "毫升",
    ]
    .iter()
    .any(|unit| {
        let Some(prefix) = word.strip_suffix(unit) else {
            return false;
        };
        let number = if prefix.is_empty() {
            previous.unwrap_or("")
        } else {
            prefix
        };
        number.strip_suffix('个').unwrap_or(number).ends_with([
            '一', '二', '三', '四', '五', '六', '七', '八', '九', '十', '百', '千', '两', '几',
            '半',
        ])
    })
}
