//! 固定语料的真实安卓 Session 主机回放；不读取或写入个人数据。
use qingjian_android::session::Session;
use serde_json::{Value, json};
use std::{fs, path::Path, time::Instant};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let whole = args.get(4).is_some_and(|v| v == "--whole");
    assert!(
        args.len() == 4 || (args.len() == 5 && whole),
        "input_quality ASSETS CASES OUTPUT [--whole]"
    );
    let cases: Vec<Value> = serde_json::from_str(&fs::read_to_string(&args[2]).unwrap()).unwrap();
    let start = Instant::now();
    let mut session = Session::open(Path::new(&args[1])).unwrap();
    let startup_ms = start.elapsed().as_secs_f64() * 1000.0;
    session
        .step("configure", r#"{"mixed":true,"learning":false}"#)
        .unwrap();
    let mut results = Vec::new();
    for case in cases {
        session.step("reset", "").unwrap();
        let mut frame = Value::Null;
        let mut times = Vec::new();
        let keys = case["keys"].as_str().unwrap();
        if whole {
            // 快速核对最终候选，不把整串一次输入的耗时混入逐键统计。
            frame = session.step("input", keys).unwrap();
        } else {
            for c in keys.chars() {
                let start = Instant::now();
                frame = session.step("input", &c.to_string()).unwrap();
                times.push(start.elapsed().as_secs_f64() * 1000.0);
            }
        }
        results.push(json!({"id":case["id"],"category":case["category"],"split":case["split"],
            "keys":keys,"expected":case["expected"],"candidates":frame["candidates"],"keyMs":times}));
    }
    fs::write(
        &args[3],
        serde_json::to_string_pretty(&json!({"startupMs":startup_ms,"cases":results})).unwrap(),
    )
    .unwrap();
    println!("recorded {} cases", results.len());
}
