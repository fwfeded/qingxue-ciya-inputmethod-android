//! 公开手机常用补充，只填缺词／缺释义，不覆盖基础频次或用户词库。
use std::{collections::HashSet, path::Path};

pub fn sources(directory: &Path) -> Result<(String, String), String> {
    let mut dictionary =
        std::fs::read_to_string(directory.join("dict.tsv")).map_err(|e| e.to_string())?;
    let mut glossary =
        std::fs::read_to_string(directory.join("glossary-en.tsv")).map_err(|e| e.to_string())?;
    let file = directory.join("mobile-common.tsv");
    if !file.exists() {
        return Ok((dictionary, glossary));
    }
    let source = std::fs::read_to_string(file).map_err(|e| e.to_string())?;
    let known_words: HashSet<(&str, &str)> = dictionary
        .lines()
        .filter_map(|line| {
            let mut fields = line.split('\t');
            Some((fields.next()?, fields.next()?))
        })
        .collect();
    let known_glosses: HashSet<&str> = glossary
        .lines()
        .filter_map(|line| line.split('\t').next())
        .collect();
    let mut words = String::new();
    let mut glosses = String::new();
    for (index, line) in source.lines().enumerate() {
        if line.trim().is_empty() || line.starts_with('#') {
            continue;
        }
        let fields: Vec<&str> = line.split('\t').collect();
        if fields.len() != 4 || fields.iter().any(|s| s.is_empty()) {
            return Err(format!("手机词库第 {} 行格式错误", index + 1));
        }
        if !known_words.contains(&(fields[0], fields[1])) {
            words.push_str(&format!("\n{}\t{}\t{}", fields[0], fields[1], fields[2]));
        }
        if !known_glosses.contains(fields[0]) {
            glosses.push_str(&format!("\n{}\t{}", fields[0], fields[3]));
        }
    }
    dictionary.push_str(&words);
    glossary.push_str(&glosses);
    Ok((dictionary, glossary))
}
