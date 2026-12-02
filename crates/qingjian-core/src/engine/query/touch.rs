//! 触屏提供的近邻按键只参与整词精确读音查询。原始组合串和主查询始终使用实际按键。

use super::chinese_candidate;
use crate::engine::Engine;
use crate::engine::learning::Learner;
use crate::ranking::{self, Scored};
use crate::{Candidate, parser, sentence};

const MAX_KEYS: usize = 24;
const MAX_POSITIONS: usize = 2;
const MAX_READINGS: usize = 2;
const MAX_WORDS: usize = 2;
const PROTECTED_LITERAL_WORDS: usize = 3;

impl Engine {
    /// 收一个实际按下的字母，以及触点靠近的另一个字母。无几何信息的事件直接用 push。
    pub fn push_touch_letter(&mut self, key: char, neighbor: char) {
        self.push(key);
        if key.is_ascii_lowercase()
            && neighbor.is_ascii_lowercase()
            && key != neighbor
            && self.accepts_touch_neighbors()
        {
            self.composition.mark_neighbor(neighbor as u8);
        }
    }

    fn accepts_touch_neighbors(&self) -> bool {
        !self.english_mode
            && self.shuangpin.is_none()
            && !self.zhuyin
            && self.code.is_none()
            && self.aux_code.is_none()
            && !self.expression_mode()
            && !self.question_mode()
            && !self.raw_mode()
    }

    fn active_neighbors(&self) -> impl Iterator<Item = (usize, u8)> + '_ {
        let len = self.composition.scope().len();
        self.composition
            .neighbors()
            .rev()
            .filter(move |(i, _)| *i < len)
            .take(MAX_POSITIONS)
    }

    pub(super) fn touch_candidates(&self) -> Vec<Candidate> {
        let keys = self.composition.scope();
        if !(2..=MAX_KEYS).contains(&keys.len())
            || self.active_neighbors().next().is_none()
            || !self.accepts_touch_neighbors()
            || !keys.bytes().all(|b| b.is_ascii_lowercase())
        {
            return Vec::new();
        }
        let mut scored = Vec::new();
        let dictionaries = self.all_dictionaries();
        for (index, neighbor) in self.active_neighbors() {
            let mut alternative = keys.to_owned();
            alternative.replace_range(index..index + 1, &char::from(neighbor).to_string());
            if !parser::is_fully_segmentable(&alternative) {
                continue;
            }
            let Ok(readings) = parser::segment(&alternative) else {
                continue;
            };
            for reading in readings
                .iter()
                .filter(|r| r.incomplete_count() == 0)
                .take(MAX_READINGS)
            {
                let pattern = reading.patterns();
                for dictionary in &dictionaries {
                    for hit in dictionary.lookup_exact(&pattern) {
                        if !hit.syllables().flat_map(str::bytes).eq(alternative.bytes()) {
                            continue;
                        }
                        scored.push(Scored {
                            hit,
                            full_last: true,
                            coverage: keys.len(),
                            abbreviated: 0,
                            weight: self.learner.weight(hit.text),
                            penalty: 0.0,
                        });
                    }
                }
            }
        }
        let log_total = (self.total_frequency() as f64).max(1.0).ln();
        ranking::rank(&mut scored, MAX_WORDS, |item| {
            let hit = &item.hit;
            let prob = sentence::transition_log_prob(
                &*self.language_model,
                self.personal(),
                self.chain.context(),
                hit.text,
                sentence::fallback_log_prob(hit.frequency, log_total),
            );
            (self.learner.choice_weight(keys, hit.text), prob)
        });
        scored.iter().map(|s| chinese_candidate(s, None)).collect()
    }

    pub(super) fn insert_touch_candidates(
        &self,
        items: &mut Vec<Candidate>,
        neighbors: Vec<Candidate>,
    ) {
        if neighbors.is_empty() {
            return;
        }
        let keys = self.composition.scope();
        // 保留原首选和接下来的两个精确同音候选。自定义短语随后按其固定位置插入。
        let mut slot = usize::from(!items.is_empty());
        while slot < items.len().min(PROTECTED_LITERAL_WORDS)
            && items[slot]
                .syllables
                .iter()
                .flat_map(|s| s.bytes())
                .eq(keys.bytes())
        {
            slot += 1;
        }
        for candidate in neighbors {
            if let Some(index) = items
                .iter()
                .position(|existing| existing.text == candidate.text)
            {
                if index < slot {
                    continue;
                }
                items.remove(index);
            }
            items.insert(slot, candidate);
            slot += 1;
        }
    }

    pub(in crate::engine) fn touch_matches(&self, candidate: &Candidate) -> bool {
        let keys = self.composition.scope();
        if !(2..=MAX_KEYS).contains(&keys.len())
            || self.active_neighbors().next().is_none()
            || !self.accepts_touch_neighbors()
        {
            return false;
        }
        self.active_neighbors().any(|(index, neighbor)| {
            candidate.syllables.iter().flat_map(|s| s.bytes()).eq(keys
                .bytes()
                .enumerate()
                .map(|(i, byte)| if i == index { neighbor } else { byte }))
        })
    }
}
