//! 连续全拼只试一个局部错键，长简拼和明确的音节边界仍按原输入解释。
use super::{Correction, Edit, MAX_LETTERS, typo};
use crate::parser;
use std::cmp::Reverse;

const MAX_PHRASE: usize = 80;
const MAX_REPAIRS: usize = 8;

pub(crate) fn long_eligible(input: &str) -> bool {
    (MAX_LETTERS + 1..=MAX_PHRASE).contains(&input.len())
        && input.bytes().all(|b| b.is_ascii_lowercase())
}

pub(crate) fn repeated_inside(input: &str) -> bool {
    long_eligible(input)
        && input.as_bytes()[..input.len() - 1]
            .windows(2)
            .any(|pair| pair[0] == pair[1])
}

/// 只有改完后完全拼得通的变体才进词图。换位和连按优先，至多给八个读法评分。
pub(crate) fn long_candidates(
    input: &str,
    support: impl Fn(&Correction) -> u32,
) -> Vec<Correction> {
    if !long_eligible(input) {
        return Vec::new();
    }
    let window = parser::edit_window(input);
    if window.is_empty() {
        return Vec::new();
    }
    let literal = parser::is_fully_segmentable(input);
    let bytes = input.as_bytes();
    let n = bytes.len();
    let mut buf = [0u8; MAX_PHRASE + 1];
    buf[..n].copy_from_slice(bytes);
    let mut found = Vec::new();
    let mut check = |edited: &[u8], edit: Edit, priority: u8| {
        let corrected = std::str::from_utf8(edited).expect("lowercase keys");
        if parser::is_fully_segmentable(corrected) {
            found.push((priority, edit, corrected.to_owned()));
        }
    };
    for i in window {
        if i >= n {
            continue;
        }
        // 连按更早的那个位置有可能是合法音节边界。删掉后一个重复键。
        let repeated = i > 0 && bytes[i] == bytes[i - 1];
        if i + 1 < n && (repeated || !literal && bytes[i] != bytes[i + 1]) {
            buf[i..n - 1].copy_from_slice(&bytes[i + 1..]);
            check(
                &buf[..n - 1],
                Edit::Delete {
                    index: i,
                    removed: bytes[i] as char,
                },
                if repeated { 0 } else { 3 },
            );
            buf[i..n].copy_from_slice(&bytes[i..]);
        }
        if literal {
            continue;
        }
        if i + 1 < n && bytes[i] != bytes[i + 1] {
            buf.swap(i, i + 1);
            check(
                &buf[..n],
                Edit::Transpose {
                    index: i,
                    first: bytes[i] as char,
                    second: bytes[i + 1] as char,
                },
                0,
            );
            buf.swap(i, i + 1);
        }
        for letter in b'a'..=b'z' {
            if typo::adjacent(bytes[i] as char, letter as char) {
                buf[i] = letter;
                check(
                    &buf[..n],
                    Edit::Substitute {
                        index: i,
                        from: bytes[i] as char,
                    },
                    1,
                );
            }
        }
        buf[i + 1..=n].copy_from_slice(&bytes[i..]);
        for letter in b'a'..=b'z' {
            if bytes[i] == letter {
                continue;
            }
            buf[i] = letter;
            check(&buf[..=n], Edit::Insert { index: i }, 2);
        }
        buf[i..n].copy_from_slice(&bytes[i..]);
    }
    found.sort_by_key(|x| x.0);
    // 一个漏键可能允许十几种合法补法。先查出错处附近有没有对应的常用词，
    // 再把有限的整句搜索名额分配给有词库依据的读法，不按字母顺序截断。
    let mut choices: Vec<_> = found
        .into_iter()
        .flat_map(|(priority, edit, corrected)| {
            parser::complete_readings(&corrected, 3)
                .into_iter()
                .map(move |segmentation| {
                    (
                        priority,
                        Correction {
                            original: input.to_owned(),
                            corrected: corrected.clone(),
                            edit: edit.clone(),
                            segmentation,
                        },
                    )
                })
        })
        .take(48)
        .collect();
    if choices.len() > MAX_REPAIRS {
        choices.sort_by_cached_key(|(priority, candidate)| {
            let evidence = if matches!(*priority, 0 | 3) {
                0
            } else {
                support(candidate)
            };
            (
                *priority != 0,
                *priority == 3,
                Reverse(evidence),
                *priority,
                candidate.segmentation.syllables.len(),
            )
        });
    }
    choices
        .into_iter()
        .map(|(_, candidate)| candidate)
        .take(MAX_REPAIRS)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_complete_repairs_in_the_middle() {
        let intended = "mingtianzaoshangjiudianjian";
        for wrong in [
            "minngtianzaoshangjiudianjian",
            "mingtianzaoshangijudianjian",
            "mingtianzaosgangjiudianjian",
        ] {
            let variants = long_candidates(wrong, |_| 0);
            assert!(variants.len() <= MAX_REPAIRS);
            assert!(
                variants
                    .iter()
                    .all(|v| v.segmentation.incomplete_count() == 0)
            );
            assert!(variants.iter().any(|v| v.corrected == intended), "{wrong}");
        }
        for skip in [
            "nhao",
            "mingtian'zaoshangijudianjian",
            "mingtianzaoshangijudianjian!",
            &"a".repeat(81),
            &"w".repeat(48),
        ] {
            assert!(long_candidates(skip, |_| 0).is_empty());
        }
    }
}
