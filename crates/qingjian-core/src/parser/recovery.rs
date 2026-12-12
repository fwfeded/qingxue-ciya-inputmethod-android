//! 单次错键的可达边界。只判定有没有必要分词，不决定最终读音。
use super::{
    MAX_SYLLABLE_LEN, RARE_SYLLABLES, SYLLABLE_TRIE, Segmentation, Syllable, initial_lengths,
};
use std::ops::RangeInclusive;

/// 全串切不通时，一次前向扫描定位最长可读前缀。完整音节和声母能继续，
/// 其余未完成音节只能截在最后。这里的输入不含分隔符。
pub(crate) fn longest_readable_prefix(text: &str) -> usize {
    debug_assert!(text.bytes().all(|b| b.is_ascii_lowercase()));
    let mut reachable = vec![false; text.len() + 1];
    reachable[0] = true;
    let mut longest = 0;
    for start in 0..text.len() {
        if !reachable[start] {
            if start >= longest {
                break;
            }
            continue;
        }
        let rest = &text[start..];
        let hits = SYLLABLE_TRIE.matches(rest);
        longest = longest.max(start + usize::from(hits.matched));
        for len in hits.lengths().chain(initial_lengths(rest)) {
            reachable[start + len] = true;
            longest = longest.max(start + len);
        }
    }
    longest
}

/// 换位后可以保留最后一个未完成音节。此前的部分必须都可完整拼读。
pub(crate) fn may_have_partial_end(text: &str) -> bool {
    let n = text.len();
    if !text.is_ascii() || n > 128 {
        return true;
    }
    let mut reachable = [false; 129];
    reachable[0] = true;
    for i in 0..n {
        if !reachable[i] {
            continue;
        }
        let rest = &text[i..];
        let hits = SYLLABLE_TRIE.matches(rest);
        if hits.whole_is_prefix || initial_lengths(rest).any(|len| len == rest.len()) {
            return true;
        }
        for len in hits.lengths() {
            reachable[i + len] = true;
        }
    }
    reachable[n]
}

/// 一处编辑至多跨越两个音节（相邻换位），改动的左右各最多有一个不完整的音节。
/// 若完整前缀和后缀间的缺口更长，不可能一次修好，直接交给简拼搜索。
pub(crate) fn edit_window(text: &str) -> RangeInclusive<usize> {
    let n = text.len();
    debug_assert!(text.is_ascii() && n <= 128);
    let mut left = [false; 129];
    let mut right = [false; 129];
    left[0] = true;
    right[n] = true;
    for i in 0..n {
        if left[i] {
            for len in SYLLABLE_TRIE.matches(&text[i..]).lengths() {
                left[i + len] = true;
            }
        }
    }
    for i in (0..n).rev() {
        right[i] = SYLLABLE_TRIE
            .matches(&text[i..])
            .lengths()
            .any(|len| right[i + len]);
    }
    let prefix = left.iter().rposition(|&v| v).unwrap_or(0);
    let suffix = right.iter().position(|&v| v).unwrap_or(n);
    suffix.saturating_sub(MAX_SYLLABLE_LEN + 1)..=n.min(prefix + MAX_SYLLABLE_LEN)
}

/// 全拼纠错时的短路径。不复制每个前缀的简拼组合，只在同样长的合法路径间分岔。
/// 例如整句里的 sange 同时保留 sang e 和 san ge，交给词图而非拼音长度来选择。
pub(crate) fn complete_readings(text: &str, limit: usize) -> Vec<Segmentation> {
    let n = text.len();
    if n == 0 || n > 128 || !text.is_ascii() || limit == 0 {
        return Vec::new();
    }
    let mut cost = [(u8::MAX, u8::MAX); 129];
    let mut next = [0u8; 129];
    cost[n] = (0, 0);
    for start in (0..n).rev() {
        let rest = &text[start..];
        for len in SYLLABLE_TRIE.matches(rest).lengths() {
            let (count, rare) = cost[start + len];
            if count == u8::MAX {
                continue;
            }
            let score = (
                count + 1,
                rare + u8::from(RARE_SYLLABLES.contains(&&rest[..len])),
            );
            if score < cost[start] {
                cost[start] = score;
                next[start] = 0;
            }
            if score == cost[start] {
                next[start] |= 1 << len;
            }
        }
    }
    let mut readings = Vec::new();
    let mut boundaries = Vec::new();
    let mut pos = 0;
    let mut edges = next[pos];
    loop {
        if pos == n {
            let syllables = boundaries
                .iter()
                .map(|&(i, j)| Syllable::complete(&text[i..j]))
                .collect();
            readings.push(Segmentation { syllables });
            if readings.len() == limit {
                break;
            }
        }
        if edges == 0 {
            let Some((start, end)) = boundaries.pop() else {
                break;
            };
            pos = start;
            edges = next[pos] & ((1 << (end - start)) - 1);
        } else {
            let len = edges.ilog2() as usize;
            boundaries.push((pos, pos + len));
            pos += len;
            edges = next[pos];
        }
    }
    readings
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::correction::{Edit, loose_segmentation, variants};
    use crate::parser::is_fully_segmentable;

    #[test]
    fn longest_readable_prefix_matches_removing_one_letter_at_a_time() {
        for (i, syllable) in crate::parser::SYLLABLES.iter().enumerate() {
            for tail in ["vu", "shii", "zhov", "xnvv", "i", "vg", "ui", "shurumethod"] {
                let text = if i % 2 == 0 {
                    format!("{syllable}{tail}")
                } else {
                    format!("{tail}{syllable}")
                };
                let expected = (1..=text.len())
                    .rev()
                    .find(|&end| crate::parser::segment(&text[..end]).is_ok())
                    .unwrap_or(0);
                assert_eq!(longest_readable_prefix(&text), expected, "{text}");
            }
        }
    }

    #[test]
    fn complete_paths_keep_equal_cost_boundaries_and_a_strict_limit() {
        let readings = complete_readings("sange", 3);
        assert_eq!(
            readings.iter().map(|s| s.joined("'")).collect::<Vec<_>>(),
            ["sang'e", "san'ge"]
        );
        assert_eq!(complete_readings("sangesangesange", 3).len(), 3);
        for text in ["", "ff", "zho", "sange🙂", &"a".repeat(129)] {
            assert!(complete_readings(text, 3).is_empty());
        }
        assert_eq!(
            complete_readings(&"a".repeat(128), 2)[0].syllables.len(),
            128
        );
    }

    #[test]
    fn all_valid_edits_are_inside_the_window() {
        for input in [
            "mingtianijudianjian",
            "zhongguorenmni",
            "wozaiditiezahn",
            "zzzzzzzzzzzzzzzzz",
            "guangzhouyoumeiyou",
            "mingtain",
            "shurufashurufashurfau",
            "migntia",
            "nihaozh",
        ] {
            for (edit, variant) in variants(input) {
                if let Edit::Transpose { .. } = edit
                    && loose_segmentation(&variant).is_some()
                {
                    assert!(may_have_partial_end(&variant), "{input} {variant}");
                }
                if is_fully_segmentable(&variant) {
                    let index = match edit {
                        Edit::Transpose { index, .. }
                        | Edit::Insert { index }
                        | Edit::Delete { index, .. }
                        | Edit::Substitute { index, .. } => index,
                    };
                    assert!(edit_window(input).contains(&index), "{input} {variant}");
                }
            }
        }
    }
}
