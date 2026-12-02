//! 选区事务负例覆盖上下文变化、焦点切换、Unicode 和过期撤回。
use super::*;
fn sample() -> Snapshot {
    Snapshot {
        session: 3,
        text: "😀：嗯我我明天不去\n带伞".into(),
        start: 3,
        end: 10,
    }
}
#[test]
fn only_selection_changes_and_undo_restores_every_character() {
    let before = sample();
    assert_eq!(source(&before).unwrap(), "嗯我我明天不去");
    let plan = adopt(&before, &before, "我明天不去。").unwrap();
    assert_eq!(plan.after.text, "😀：我明天不去。\n带伞");
    let reverse = undo(&plan, &plan.after).unwrap();
    assert_eq!(reverse.after.text, before.text);
}
#[test]
fn stale_context_cursor_and_editor_never_adopt() {
    let before = sample();
    for current in [
        Snapshot {
            text: before.text.replace("带伞", "带包"),
            ..before.clone()
        },
        Snapshot {
            start: 4,
            ..before.clone()
        },
        Snapshot {
            session: 4,
            ..before.clone()
        },
    ] {
        assert!(adopt(&before, &current, "我明天不去。").is_err());
    }
}
#[test]
fn later_edit_or_cursor_move_invalidates_undo() {
    let before = sample();
    let plan = adopt(&before, &before, "我明天不去。").unwrap();
    let changed = Snapshot {
        text: plan.after.text.replace("带伞", "带包"),
        ..plan.after.clone()
    };
    assert!(undo(&plan, &changed).is_err());
    assert!(
        undo(
            &plan,
            &Snapshot {
                start: 0,
                ..plan.after.clone()
            }
        )
        .is_err()
    );
}
#[test]
fn reject_changed_negations_and_empty_output() {
    let before = sample();
    assert!(adopt(&before, &before, "我明天去。").is_err());
    assert!(adopt(&before, &before, "").is_err());
}
#[test]
fn reject_broken_surrogates_empty_and_out_of_bounds_selection() {
    for (start, end) in [(1, 3), (3, 3), (3, 100)] {
        assert!(
            source(&Snapshot {
                start,
                end,
                ..sample()
            })
            .is_err()
        );
    }
    assert!(
        source(&Snapshot {
            session: 3,
            text: "字".repeat(601),
            start: 0,
            end: 601
        })
        .is_err()
    );
}
#[test]
fn reverse_selection_preserves_context() {
    let before = Snapshot {
        start: 10,
        end: 3,
        ..sample()
    };
    let plan = adopt(&before, &before, "我明天不去。").unwrap();
    assert_eq!(plan.start, 3);
    assert_eq!(plan.end, 10);
}
