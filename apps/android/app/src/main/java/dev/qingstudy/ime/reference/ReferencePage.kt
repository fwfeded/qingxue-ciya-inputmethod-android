//! 单次从索引加载的词条；下一起点用于按需浏览同一词头余下的义项。
package dev.qingstudy.ime

data class ReferencePage(val hits: List<ReferenceHit>, val nextOffset: Int?)
