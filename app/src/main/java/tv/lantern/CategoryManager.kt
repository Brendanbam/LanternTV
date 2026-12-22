package tv.lantern

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

private val protectedCategories = setOf("All", "Favorites")

fun applyCategoryPreferences(
    categories: List<String>,
    hidden: Set<String>,
    pinned: List<String>,
): List<String> {
    if (categories.isEmpty()) return emptyList()
    val visible = categories.filter { it in protectedCategories || it !in hidden }
    val pinnedSet = pinned.toSet()
    val pinnedHead = pinned.filter { it in visible }
    val rest = visible.filter { it !in pinnedSet }
    return (pinnedHead + rest).distinct()
}

fun Main.hiddenCategories(scope: String): Set<String> =
    p.text("hiddenCats:$scope")
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

fun Main.pinnedCategories(scope: String): List<String> =
    p.text("pinnedCats:$scope")
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

fun Main.toggleHiddenCategory(scope: String, category: String) {
    if (category in protectedCategories) return
    val next = hiddenCategories(scope).toMutableSet()
    if (!next.add(category)) next.remove(category)
    p.save("hiddenCats:$scope", next.joinToString("\n"))
}

fun Main.togglePinnedCategory(scope: String, category: String) {
    if (category in protectedCategories) return
    val next = pinnedCategories(scope).toMutableList()
    if (category in next) next.remove(category) else next.add(0, category)
    p.save("pinnedCats:$scope", next.joinToString("\n"))
}

fun Main.resetCategoryPreferences(scope: String) {
    p.save("hiddenCats:$scope", "")
    p.save("pinnedCats:$scope", "")
}

@Composable
fun Main.CategoryManagerDialog(
    scope: String,
    title: String,
    categories: List<String>,
    onClose: () -> Unit,
) {
    val hidden = hiddenCategories(scope)
    val pinned = pinnedCategories(scope)
    val manageable =
        remember(categories) {
            categories.filter { it.isNotBlank() && it !in protectedCategories }.distinct()
        }

    Dialog(onDismissRequest = onClose) {
        GlassCard(
            Modifier.fillMaxWidth().padding(4.dp),
            shape = roundLg,
            backgroundColor = Color(0xFF0E131D),
            hairline = true,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        T("Manage $title Categories", 20, true, cream)
                        T("Pin favorites to the front or hide clutter", 13, false, textSecondary)
                    }
                    H {
                        Chip("Reset") { resetCategoryPreferences(scope) }
                        Chip("Done", true) { onClose() }
                    }
                }
                if (manageable.isEmpty()) {
                    T("No custom categories available yet.", 14, false, textSecondary)
                } else {
                    val uniqueManageable = remember(manageable) { manageable.distinct() }
                    LazyColumn(
                        Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            uniqueManageable,
                            key = { "cat-mgr-$it" },
                            contentType = { "manageCategory" },
                        ) { cat ->
                            val isHidden = cat in hidden
                            val isPinned = cat in pinned
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(round)
                                    .background(if (isHidden) Color(0xFF0B0F17) else Color(0xFF141A26))
                                    .border(0.75.dp, if (isPinned) amber.copy(alpha = 0.45f) else glassBorder, round)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                T(
                                    cat,
                                    15,
                                    isPinned,
                                    if (isHidden) textMuted else cream,
                                    Modifier.weight(1f),
                                    lines = 1,
                                )
                                H {
                                    Chip(if (isPinned) "Pinned" else "Pin", isPinned) {
                                        togglePinnedCategory(scope, cat)
                                    }
                                    Chip(if (isHidden) "Hidden" else "Visible", !isHidden) {
                                        toggleHiddenCategory(scope, cat)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
