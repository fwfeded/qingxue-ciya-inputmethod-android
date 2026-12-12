/// 候选的音节逐个对到输入上的结果：上屏时按它消耗拼音、记个人敲错表。
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Alignment {
    /// 消耗的输入字节数（含跳过的 `'`）。
    pub consumed: usize,

    /// 靠敲错变体对上的音节：(敲的那段字母, 候选的音节)。模糊音对上的不算。
    pub typos: Vec<(String, String)>,
}

impl Alignment {
    /// 先用和候选查询相同的合法切分对齐整段简拼。相邻声母也可能拼成一个
    /// 声母或完整音节，逐字取最长前缀会多吃后一个字的声母，或误记成纠错。
    pub(super) fn abbreviated(input: &str, syllables: &[String]) -> Option<Self> {
        if syllables.len() < 2 || input.len() < syllables.len() {
            return None;
        }
        if let Some(rest) = syllables
            .iter()
            .try_fold(input, |s, part| s.strip_prefix(part.as_str()))
        {
            return Some(Self {
                consumed: input.len() - rest.len(),
                typos: Vec::new(),
            });
        }
        if input.len() == syllables.len()
            && input
                .bytes()
                .zip(syllables)
                .all(|(letter, actual)| actual.as_bytes().first() == Some(&letter))
        {
            return Some(Self {
                consumed: input.len(),
                typos: Vec::new(),
            });
        }
        let segments = crate::parser::segment(input).ok()?;
        let letters = segments
            .iter()
            .filter_map(|s| {
                let head = s.syllables.get(..syllables.len())?;
                head.iter()
                    .zip(syllables)
                    .enumerate()
                    .all(|(i, (part, actual))| {
                        // 末音节即使已是合法音节也可能没打完。kaifa 选「开放」
                        // 应吃掉 fa，不能因 kai f a 这个备选切分留下一个 a。
                        if part.complete && i + 1 != s.syllables.len() {
                            qingjian_dictionary::canonical_syllable(&part.text)
                                == qingjian_dictionary::canonical_syllable(actual)
                        } else {
                            actual.starts_with(&part.text)
                                || qingjian_dictionary::canonical_syllable(&part.text)
                                    == qingjian_dictionary::canonical_syllable(actual)
                        }
                    })
                    .then(|| head.iter().map(|p| p.text.len()).sum::<usize>())
            })
            .max()?;
        // 在原串中数回字母，保留分段选词尚未选中的后缀。
        let consumed = input
            .bytes()
            .enumerate()
            .filter(|(_, b)| *b != b'\'')
            .nth(letters - 1)?
            .0
            + 1;
        Some(Self {
            consumed,
            typos: Vec::new(),
        })
    }
}
