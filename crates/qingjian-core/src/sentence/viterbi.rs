//! 词图上的最优路径：bigram Viterbi + 束搜索。
//!
//! 状态只按前一个词分（束宽内），个人三元要的前二词取前驱节点的回指（它那条最优路径上的前一个词）：
//! 不扩状态，代价是三元上下文是近似的，个人数据量下够用。

use qingjian_dictionary::{Dictionary, Match, SyllablePattern};
use std::sync::Arc;

use super::{
    ABBREVIATED_SPAN_CANDIDATES, ABBREVIATED_WORD_SPAN_CANDIDATES, BEAM_WIDTH, Context, Conversion,
    FULL_WORD_SPAN_CANDIDATES, LanguageModel, MAX_WORD_SYLLABLES, MIN_PARTIAL_LETTERS, Personal,
    SPAN_CANDIDATES, SentenceWord, SpanCache, SpanWord, fallback_log_prob,
};
use crate::ranking::weight_bonus;

/// 词库里没有的孤立音节（罕见音节没有单字）按这个 log 概率兜底，让路径总能走通。
const UNKNOWN_LOG_PROB: f64 = -30.0;

/// 一条部分路径的末尾节点。
struct Node {
    /// 这个词从第几个音节开始。
    start: usize,

    /// 格子引用与词下标。只有最终回溯时才复制文字和音节，缓存途中清空也不影响搜索。
    hits: Arc<[SpanWord]>,
    index: usize,

    /// 到此为止的累计得分。
    score: f64,

    /// 累计得分里静态模型的部分（见 `Conversion::static_score`）。
    static_score: f64,

    /// 前驱在 `nodes[start]` 里的下标；`start == 0` 时无意义。
    back: usize,

    /// 是占位音节。
    placeholder: bool,

    /// 到此为止路径上模糊音 / 敲错变体的代价之和（已从 `score` 里扣掉，另记一份给调用方判断路径是不是原样）。
    penalty: f64,
}

impl Node {
    fn word(&self) -> &SpanWord {
        &self.hits[self.index]
    }
}

/// 把音节序列转成最可能的词序列。`positions` 每个位置是若干写法（第一种是敲的，其余是模糊音 / 敲错变体），
/// `cost(位置, 命中的音节)` 是那个位置命中这种写法要扣的分（敲的原样 0），
/// `weight` 是用户选择次数，`personal` 是个人 n-gram 与插值参数（没有个人数据就传 [`Personal::NONE`]），`cache` 是格子候选的缓存
/// （调用方保证它与词库、`weight`、`personal`、`cost` 一致，这些一变就清）。
///
/// 简拼位置（`w x q`）按前缀取词：每个格子的候选会多得多，由语言模型在路径上分辨。
/// 全拼句子末尾的前缀太短时不算它（多半是没打完的音节）；前面已有简拼的句子里末尾单字母就是一个音节。
pub fn convert(
    dictionaries: &[&Dictionary],
    positions: &[Vec<SyllablePattern<'_>>],
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    weight: impl Fn(&str) -> u32,
    cost: impl Fn(usize, &str) -> f64,
    cache: &mut SpanCache,
) -> Option<Conversion> {
    convert_with(
        dictionaries,
        positions,
        false,
        model,
        personal,
        weight,
        cost,
        cache,
    )
}

/// 同 [`convert`]，但全拼句子末尾的单字母也当一个音节读（`huo z…` → 或者）：
/// 给「整段拼音读法」与别的读法比分用，比分要两边覆盖同样多的字母。
pub fn convert_whole(
    dictionaries: &[&Dictionary],
    positions: &[Vec<SyllablePattern<'_>>],
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    weight: impl Fn(&str) -> u32,
    cost: impl Fn(usize, &str) -> f64,
    cache: &mut SpanCache,
) -> Option<Conversion> {
    convert_with(
        dictionaries,
        positions,
        true,
        model,
        personal,
        weight,
        cost,
        cache,
    )
}

/// [`convert`] 与 [`convert_whole`] 的共同实现，`keep_partial` 选哪种；只要最优的一条。
#[allow(clippy::too_many_arguments)]
pub fn convert_with(
    dictionaries: &[&Dictionary],
    positions: &[Vec<SyllablePattern<'_>>],
    keep_partial: bool,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    weight: impl Fn(&str) -> u32,
    cost: impl Fn(usize, &str) -> f64,
    cache: &mut SpanCache,
) -> Option<Conversion> {
    convert_paths(
        dictionaries,
        positions,
        keep_partial,
        1,
        model,
        personal,
        weight,
        cost,
        cache,
    )
    .into_iter()
    .next()
}

/// 得分最高的前 `k` 条路径（最多束宽条，按得分降序，文本相同的只留一条）：给重打分用。
#[allow(clippy::too_many_arguments)]
pub fn convert_paths(
    dictionaries: &[&Dictionary],
    positions: &[Vec<SyllablePattern<'_>>],
    keep_partial: bool,
    k: usize,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    weight: impl Fn(&str) -> u32,
    cost: impl Fn(usize, &str) -> f64,
    cache: &mut SpanCache,
) -> Vec<Conversion> {
    convert_paths_in_context(
        dictionaries,
        positions,
        keep_partial,
        k,
        model,
        personal,
        Context::START,
        weight,
        cost,
        cache,
    )
}

/// 分段选词后的词图继续使用已确认的前二词；普通离线评测仍从句首开始。
#[allow(clippy::too_many_arguments)]
pub fn convert_paths_in_context(
    dictionaries: &[&Dictionary],
    positions: &[Vec<SyllablePattern<'_>>],
    keep_partial: bool,
    k: usize,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    initial: Context<'_>,
    weight: impl Fn(&str) -> u32,
    cost: impl Fn(usize, &str) -> f64,
    cache: &mut SpanCache,
) -> Vec<Conversion> {
    let Some((last, head)) = positions.split_last() else {
        return Vec::new();
    };
    let Some(&last) = last.first() else {
        return Vec::new();
    };
    let abbreviated_head = head.iter().any(|p| p.first().is_none_or(|t| !t.complete));
    let positions = if keep_partial
        || last.complete
        || abbreviated_head
        || last.text.len() >= MIN_PARTIAL_LETTERS
    {
        positions
    } else {
        head
    };
    let n = positions.len();
    if n == 0 || k == 0 {
        return Vec::new();
    }
    let total: f64 = dictionaries
        .iter()
        .map(|d| d.total_frequency() as f64)
        .sum::<f64>()
        .max(1.0);
    let log_total = total.ln();

    let incomplete = positions
        .iter()
        .filter(|position| position.first().is_some_and(|p| !p.complete))
        .count();
    let long_abbreviation = super::long_abbreviation(n, incomplete);
    // nodes[i]：覆盖前 i 个音节、以某个词结尾的部分路径；nodes[0] 是虚拟起点
    let mut nodes: Vec<Vec<Node>> = (0..=n).map(|_| Vec::new()).collect();
    nodes[0].push(Node {
        start: 0,
        hits: Arc::default(),
        index: 0,
        score: 0.0,
        static_score: 0.0,
        back: 0,
        placeholder: false,
        penalty: 0.0,
    });
    for start in 0..n {
        if nodes[start].is_empty() {
            continue;
        }
        let mut any = false;
        for end in start + 1..=n.min(start + MAX_WORD_SYLLABLES) {
            let span = &positions[start..end];
            let hits = cache.get_or_insert_with(SpanCache::key(span), || {
                span_candidates(dictionaries, span, start, personal, &weight, &cost)
            });
            if hits.is_empty() {
                continue;
            }
            any = true;
            for (index, hit) in hits.iter().enumerate() {
                let ending = if long_abbreviation && end == n && start > 0 {
                    model.abbreviated_ending_score(&hit.text)
                } else {
                    0.0
                };
                let bonus = weight_bonus(weight(&hit.text));
                let fallback = fallback_log_prob(hit.frequency, log_total);
                for (score, back, static_step) in predecessors(
                    &nodes,
                    start,
                    &hit.text,
                    model,
                    personal,
                    fallback,
                    k.min(3),
                    initial,
                    long_abbreviation,
                ) {
                    let previous = &nodes[start][back];
                    let penalty = previous.penalty + hit.penalty;
                    let static_score = previous.static_score + static_step + ending;
                    let score = score + bonus - hit.penalty + ending;
                    insert(&mut nodes[end], score, || Node {
                        start,
                        hits: Arc::clone(&hits),
                        index,
                        score,
                        static_score,
                        back,
                        placeholder: false,
                        penalty,
                    });
                }
            }
        }
        // 这个音节连单字都查不到：用音节本身占位，别让整句断掉
        if !any {
            let text = positions[start][0].text;
            // 占位分数固定，与上文无关，直接接到已降序排列的第一条路径上。
            let back = 0;
            let score = nodes[start][back].score + UNKNOWN_LOG_PROB;
            let penalty = nodes[start][back].penalty;
            let static_score = nodes[start][back].static_score + UNKNOWN_LOG_PROB;
            insert(&mut nodes[start + 1], score, || Node {
                start,
                hits: Arc::from([SpanWord {
                    text: text.to_owned(),
                    syllables: vec![text.to_owned()],
                    frequency: 0,
                    penalty: 0.0,
                }]),
                index: 0,
                score,
                static_score,
                back,
                placeholder: true,
                penalty,
            });
        }
    }
    let mut paths: Vec<Conversion> = Vec::with_capacity(k.min(nodes[n].len()));
    for index in 0..nodes[n].len() {
        if paths.len() >= k {
            break;
        }
        let conversion = backtrack(&nodes, n, index);
        if !paths.iter().any(|p| p.text == conversion.text) {
            paths.push(conversion);
        }
    }
    paths
}

/// 从 `nodes[position][index]` 回溯出整条路径。
fn backtrack(nodes: &[Vec<Node>], mut position: usize, mut index: usize) -> Conversion {
    let score = nodes[position][index].score;
    let static_score = nodes[position][index].static_score;
    let penalty = nodes[position][index].penalty;
    let mut words: Vec<SentenceWord> = Vec::new();
    while position > 0 {
        let node = &nodes[position][index];
        words.push(SentenceWord {
            text: node.word().text.clone(),
            syllables: node.word().syllables.clone(),
            placeholder: node.placeholder,
        });
        position = node.start;
        index = node.back;
    }
    words.reverse();
    let mut text = String::new();
    let mut syllables = Vec::new();
    for word in &words {
        text.push_str(&word.text);
        syllables.extend(word.syllables.iter().cloned());
    }
    Conversion {
        text,
        syllables,
        words,
        score,
        static_score,
        penalty,
    }
}

/// 一个格子里的候选词：所有词库的精确命中，按词频（加用户选择次数与个人出现次数，替代写法命中的按代价打折）取前几个。
/// 个人次数只在这里保证用户常用的同音词进得了格子，不进路径打分（那是 n-gram 的事）；
/// 打折让敲错变体命中的词只在原样命中不够多时才进格子，而常用词（关系）即使打折也留得住。
/// 格子里有简拼位置时命中的是一大片不同读音的词，多留一些让语言模型去挑。
fn span_candidates(
    dictionaries: &[&Dictionary],
    span: &[Vec<SyllablePattern<'_>>],
    start: usize,
    personal: Personal<'_>,
    weight: &impl Fn(&str) -> u32,
    cost: &impl Fn(usize, &str) -> f64,
) -> Vec<SpanWord> {
    let alternatives = span.iter().any(|p| p.len() > 1);
    let penalty_of = |m: &Match<'_>| {
        if !alternatives {
            return 0.0;
        }
        m.syllables()
            .enumerate()
            .map(|(index, syllable)| cost(start + index, syllable))
            .sum::<f64>()
    };
    // 得分先算好再排：单字母简拼的格子能命中几千条，比较器里每次查两张表会让排序占掉十几毫秒
    // 词频 0 的生僻字不进词图，用户自己选过的除外：`keneng` 按 `ken eng` 切时有了 鞥 就会读出 肯鞥，压过敲错边读出的 可能
    let mut scored: Vec<(f64, f64, Match<'_>)> = dictionaries
        .iter()
        .flat_map(|d| d.lookup_exact_alt(span))
        .filter_map(|m| {
            let seen = weight(m.text) + personal.count(m.text);
            if m.frequency == 0 && seen == 0 {
                return None;
            }
            let penalty = penalty_of(&m);
            let score = f64::from(m.frequency.max(1)) * (1.0 + f64::from(seen)) * (-penalty).exp();
            Some((score, penalty, m))
        })
        .collect();
    scored.sort_by(|a, b| b.0.partial_cmp(&a.0).unwrap_or(std::cmp::Ordering::Equal));
    scored.dedup_by(|a, b| a.2.text == b.2.text);
    let abbreviated = span.iter().any(|p| p.iter().any(|t| !t.complete));
    scored.truncate(if abbreviated && span.len() >= 2 {
        ABBREVIATED_WORD_SPAN_CANDIDATES
    } else if abbreviated {
        ABBREVIATED_SPAN_CANDIDATES
    } else if span.len() >= 2 {
        FULL_WORD_SPAN_CANDIDATES
    } else {
        SPAN_CANDIDATES
    });
    scored
        .into_iter()
        .map(|(_, penalty, hit)| SpanWord {
            text: hit.text.to_owned(),
            syllables: hit.syllables().map(str::to_owned).collect(),
            frequency: hit.frequency,
            penalty,
        })
        .collect()
}

/// 多候选不能在同一个尾词处合并所有前文，否则句中的同音字永远没有备选。
/// 同一个转移只查一次静态模型，保留静态分供回溯及个人插值使用。
#[allow(clippy::too_many_arguments)]
fn predecessors(
    nodes: &[Vec<Node>],
    start: usize,
    word: &str,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    fallback: f64,
    limit: usize,
    initial: Context<'_>,
    abbreviated: bool,
) -> impl Iterator<Item = (f64, usize, f64)> + use<> {
    let mut found = [(f64::NEG_INFINITY, 0, 0.0); 3];
    let limit = limit.min(found.len()).min(nodes[start].len());
    for (index, previous) in nodes[start].iter().enumerate() {
        let context = if start == 0 {
            initial
        } else {
            Context {
                previous: Some(&previous.word().text),
                earlier: if previous.start > 0 {
                    Some(&nodes[previous.start][previous.back].word().text)
                } else {
                    initial.previous
                },
            }
        };
        let base = if abbreviated {
            // 不将上一次上屏或外部编辑器的词当作本句中的间隔搭配。
            let local = Context {
                previous: context.previous,
                earlier: if start > 0 && previous.start > 0 {
                    context.earlier
                } else {
                    None
                },
            };
            model.abbreviated_log_prob(local, word)
        } else {
            model.log_prob(context.previous, word)
        }
        .unwrap_or(fallback);
        let score = previous.score + personal.blend(context, word, base);
        let filled = index.min(limit);
        let at = found[..filled].partition_point(|entry| !entry.0.total_cmp(&score).is_lt());
        if at < limit {
            found[at..limit].rotate_right(1);
            found[at] = (score, index, base);
        }
    }
    found.into_iter().take(limit)
}

/// 目标位置尚未作为前驱使用，插入时即可截断。同分按到达顺序保留，与稳定排序一致。
fn insert(nodes: &mut Vec<Node>, score: f64, make: impl FnOnce() -> Node) {
    let at = nodes.partition_point(|node| node.score >= score);
    if at < BEAM_WIDTH {
        if nodes.len() == BEAM_WIDTH {
            nodes.pop();
        }
        nodes.insert(at, make());
    }
}

#[cfg(test)]
#[path = "tests/viterbi.rs"]
mod tests;
