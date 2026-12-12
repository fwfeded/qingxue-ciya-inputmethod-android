//! 同一个源词条的拼音或词性标签和依原顺序排列的义项。
package dev.qingstudy.ime

data class ReferenceHit(
    val bookId: String,
    val bookName: String,
    val label: String,
    val senses: List<String>,
    val fromLemma: Boolean = false,
)
