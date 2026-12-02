//! 宿主选区事务：UTF-16 范围、编辑器代次和完整原文共同约束采用与撤回。
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Eq, Deserialize, Serialize)]
pub struct Snapshot {
    pub session: u64,
    pub text: String,
    pub start: usize,
    pub end: usize,
}

#[derive(Debug, Deserialize, Serialize)]
pub struct Replacement {
    pub before: Snapshot,
    pub after: Snapshot,
    pub start: usize,
    pub end: usize,
    pub insert: String,
}

fn byte_at(text: &str, position: usize) -> Result<usize, &'static str> {
    let mut units = 0;
    for (byte, c) in text.char_indices() {
        if units == position {
            return Ok(byte);
        }
        units += c.len_utf16();
    }
    if units == position {
        Ok(text.len())
    } else {
        Err("选区位置不可靠，请重新选择")
    }
}

pub fn source(snapshot: &Snapshot) -> Result<&str, &'static str> {
    if snapshot.text.encode_utf16().count() > 32768 {
        return Err("输入内容过长，请分段整理");
    }
    let start = byte_at(&snapshot.text, snapshot.start.min(snapshot.end))?;
    let end = byte_at(&snapshot.text, snapshot.start.max(snapshot.end))?;
    let source = &snapshot.text[start..end];
    super::prompt(source)?;
    Ok(source)
}

pub fn adopt(
    before: &Snapshot,
    current: &Snapshot,
    output: &str,
) -> Result<Replacement, &'static str> {
    if before != current {
        return Err("原文或选区已变化，请重新选择后整理");
    }
    super::review(source(before)?, output, true)?;
    replace(
        before,
        before.start.min(before.end),
        before.start.max(before.end),
        output,
    )
}

pub fn undo(applied: &Replacement, current: &Snapshot) -> Result<Replacement, &'static str> {
    if &applied.after != current {
        return Err("输入已变化，不能撤回旧结果");
    }
    replace(
        current,
        applied.start,
        applied.start + applied.insert.encode_utf16().count(),
        source(&applied.before)?,
    )
}

fn replace(
    before: &Snapshot,
    start: usize,
    end: usize,
    insert: &str,
) -> Result<Replacement, &'static str> {
    let first = byte_at(&before.text, start)?;
    let last = byte_at(&before.text, end)?;
    let text = format!(
        "{}{}{}",
        &before.text[..first],
        insert,
        &before.text[last..]
    );
    let caret = start + insert.encode_utf16().count();
    Ok(Replacement {
        before: before.clone(),
        after: Snapshot {
            session: before.session,
            text,
            start: caret,
            end: caret,
        },
        start,
        end,
        insert: insert.to_owned(),
    })
}

#[cfg(test)]
mod tests;
