//! 从后往前保留切分下标。只有最终入选的路径才分配音节字符串。
use super::{
    MAX_SEGMENTATIONS, RARE_SYLLABLES, SYLLABLE_TRIE, Segmentation, Syllable, initial_lengths,
};
use std::cmp::Reverse;

#[derive(Clone, Copy, Default)]
struct Path {
    count: usize,
    incomplete: usize,
    rare: usize,
    len: usize,
    complete: bool,
    next: usize,
}

impl Path {
    fn order(&self) -> (usize, usize, usize, Reverse<usize>, usize) {
        // 相同起点的同长度音节只有一种完整性。首段相同时，后缀已经按同样规则排过。
        (
            self.count,
            self.incomplete,
            self.rare,
            Reverse(self.len),
            self.next,
        )
    }
}

pub(super) fn segment_chunk(chunk: &str, allow_partial: bool) -> Vec<Segmentation> {
    let n = chunk.len();
    let mut best = vec![Vec::<Path>::new(); n + 1];
    best[n].push(Path::default());
    for start in (0..n).rev() {
        let rest = &chunk[start..];
        let matches = SYLLABLE_TRIE.matches(rest);
        let (prefix, suffix) = best.split_at_mut(start + 1);
        let paths = &mut prefix[start];
        let mut seen = 0u8;
        let mut extend = |len: usize, complete: bool| {
            if seen & (1 << len) != 0 {
                return;
            }
            seen |= 1 << len;
            let rare = usize::from(RARE_SYLLABLES.contains(&&rest[..len]));
            for (next, tail) in suffix[len - 1].iter().enumerate() {
                paths.push(Path {
                    count: tail.count + 1,
                    incomplete: tail.incomplete + usize::from(!complete),
                    rare: tail.rare + rare,
                    len,
                    complete,
                    next,
                });
            }
        };
        for len in matches.lengths() {
            extend(len, true);
        }
        for len in initial_lengths(rest) {
            extend(len, false);
        }
        if allow_partial && matches.whole_is_prefix {
            extend(rest.len(), false);
        }
        paths.sort_unstable_by_key(Path::order);
        paths.truncate(MAX_SEGMENTATIONS);
    }
    let mut out = Vec::with_capacity(best[0].len());
    for (mut index, first) in best[0].iter().enumerate() {
        let mut start = 0;
        let mut syllables = Vec::with_capacity(first.count);
        while start < n {
            let path = best[start][index];
            let text = &chunk[start..start + path.len];
            syllables.push(if path.complete {
                Syllable::complete(text)
            } else {
                Syllable::partial(text)
            });
            start += path.len;
            index = path.next;
        }
        out.push(Segmentation { syllables });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::segment_chunk;
    use crate::parser::{SYLLABLES, prefix_oracle};

    #[test]
    fn suffix_paths_match_prefix_oracle_including_order() {
        for (i, first) in SYLLABLES.iter().enumerate() {
            for tail in [
                "",
                "zho",
                "sh",
                "ai",
                "ng",
                "ian",
                "xian",
                "sange",
                "n",
                SYLLABLES[(i * 59) % SYLLABLES.len()],
            ] {
                let input = format!("{first}{tail}");
                for partial in [false, true] {
                    assert_eq!(
                        segment_chunk(&input, partial),
                        prefix_oracle(&input, partial),
                        "{input} {partial}"
                    );
                }
            }
        }
        for input in [
            "shshshshshshshsh",
            "mingtianzaoshangijudianjian",
            "fanganzhezhongxianshi",
            &"an".repeat(80),
        ] {
            assert_eq!(
                segment_chunk(input, true),
                prefix_oracle(input, true),
                "{input}"
            );
        }
    }
}
