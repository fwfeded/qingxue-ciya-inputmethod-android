//! 在真实发行词库上验证长全拼中途的单次连按和换位，选词后不得留下错键。
use super::session;

#[test]
fn restore_long_typing_without_overwriting_the_typed_letters() {
    let mut session = session();
    let mut missing = Vec::new();
    for (keys, expected) in [
        ("mingtianzaoshangijudianjian", "明天早上九点见"),
        ("imngtianzaoshangjiudianjian", "明天早上九点见"),
        ("buyaoshanchuyuanlaidewenian", "不要删除原来的文件"),
        ("woiangzhidaojintiandetianqi", "我想知道今天的天气"),
        ("minngtianzaoshangjiudianjian", "明天早上九点见"),
        (
            "qingbazhesangeenjianyiqifaguolai",
            "请把这三个文件一起发过来",
        ),
        ("shoujiliannbushangwuxianwangluo", "手机连不上无线网络"),
        ("zhoumoyoushijianyiqichiffan", "周末有时间一起吃饭"),
        ("rengongzhinengkeyibangzhuwmoen", "人工智能可以帮助我们"),
        (
            "qingbazhesangewenjianyiqiffaguolai",
            "请把这三个文件一起发过来",
        ),
    ] {
        session.step("reset", "").unwrap();
        let frame = session.step("input", keys).unwrap();
        assert_eq!(frame["input"], keys);
        let index = frame["candidates"]
            .as_array()
            .unwrap()
            .iter()
            .take(5)
            .position(|item| item["text"] == expected);
        let Some(index) = index else {
            missing.push((keys, frame["candidates"][0]["text"].clone()));
            continue;
        };
        let commit = session.step("select", &index.to_string()).unwrap();
        assert_eq!(commit["commit"], expected, "{keys}");
        assert_eq!(commit["input"], "", "{keys}");
    }
    assert!(missing.is_empty(), "{missing:?}");
}

#[test]
fn backspace_and_raw_always_act_on_the_original_keys() {
    let mut session = session();
    let wrong = "mingtianzaoshangijudianjian";
    let corrected = session.step("input", wrong).unwrap();
    assert_eq!(corrected["candidates"][0]["text"], "明天早上九点见");
    let erased = session.step("delete", "").unwrap();
    assert_eq!(erased["input"], &wrong[..wrong.len() - 1]);
    assert_eq!(session.step("input", "n").unwrap()["input"], wrong);
    assert_eq!(session.step("raw", "").unwrap()["commit"], wrong);
    let fresh = session.step("input", "nihao").unwrap();
    assert_eq!(fresh["input"], "nihao");
    assert_eq!(fresh["candidates"][0]["text"], "你好");
}

#[test]
fn abbreviated_weekdays_and_directions_leave_room_for_other_readings() {
    let mut session = session();
    for (keys, expected, limit) in [
        ("zwwsykm", "周五晚上有空吗", 1),
        ("zwxwykm", "周五下午有空吗", 1),
        ("zwuwydianm", "中午我有点忙", 5),
        ("nikyxianjqdengw", "你可以先进去等我", 1),
        ("nxiansqdengw", "你先上去等我", 1),
        ("jtwsnykm", "今天晚上你有空吗", 1),
        ("nxianjqba", "你先进去吧", 1),
        ("nxianjqba", "你先借钱吧", 5),
        ("wshangwqzhaon", "晚上我去找你", 1),
        ("wshangwqzhaon", "我上午去找你", 5),
        ("jtxianbqgongsl", "今天先不去公司了", 1),
        ("nhyoudjnengd", "你还有多久能到", 1),
        ("wslznd", "我是来找你的", 1),
        ("mtzstxw", "明天早上提醒我", 1),
        ("xyujddais", "下雨记得带伞", 1),
        ("zpqbfwl", "照片全部发完了", 1),
    ] {
        session.step("reset", "").unwrap();
        let result = session.step("input", keys).unwrap();
        let items = result["candidates"].as_array().unwrap();
        let at = items
            .iter()
            .take(limit)
            .position(|row| row["text"] == expected);
        let index = at.unwrap_or_else(|| panic!("{keys} → {expected} not in first {limit}"));
        let frame = session.step("select", &index.to_string()).unwrap();
        assert_eq!(frame["commit"], expected);
        assert_eq!(frame["input"], "");
    }
}

#[test]
fn distinguish_a_transfer_from_travel_and_finishing() {
    let mut session = session();
    let mut missed = Vec::new();
    for (keys, expected) in [
        ("mfanbzpianfw", "麻烦把照片发我"),
        ("mfanbdzhifw", "麻烦把地址发我"),
        ("wjianyjshangcl", "文件已经上传了"),
        ("zliaoyjshangcl", "资料已经上传了"),
        ("wmenyjshangcl", "我们已经上车了"),
        ("wyjscl", "我已经上车了"),
        ("dwofwzais", "等我发完再说"),
        ("zpianqbfawl", "照片全部发完了"),
    ] {
        session.step("reset", "").unwrap();
        let result = session.step("input", keys).unwrap();
        let first = &result["candidates"][0]["text"];
        if first != expected {
            missed.push((keys, first.clone()));
        }
    }
    assert!(missed.is_empty(), "{missed:?}");
}
