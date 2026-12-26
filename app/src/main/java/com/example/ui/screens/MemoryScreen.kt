package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ConversationMessageEntity
import com.example.data.UserMemoryEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MemorySubTab {
    MEMORIES,
    CONVERSATIONS
}

private enum class MemoryFilter(val label: String, val categoryKey: String?) {
    ALL("All", null),
    LIKE("Likes", "LIKE"),
    DISLIKE("Dislikes", "DISLIKE"),
    PREFERENCE("Preferences", "PREFERENCE"),
    FACT("Facts", "FACT")
}

private val MEMORY_CATEGORIES = listOf(
    "LIKE" to "Like",
    "DISLIKE" to "Dislike",
    "PREFERENCE" to "Preference",
    "FACT" to "Fact"
)

@Composable
fun MemoryScreen(
    memories: List<UserMemoryEntity>,
    conversations: List<ConversationMessageEntity>,
    activityCount: Int,
    scheduleCount: Int,
    assistantName: String,
    onAddMemory: (category: String, content: String) -> Unit,
    onUpdateMemory: (UserMemoryEntity) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onClearAllMemories: () -> Unit,
    onDeleteConversationMessage: (Long) -> Unit,
    onClearAllConversations: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by rememberSaveable { mutableStateOf(MemorySubTab.MEMORIES) }
    var selectedFilter by remember { mutableStateOf(MemoryFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<UserMemoryEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val likesCount = remember(memories) { memories.count { it.category.equals("LIKE", true) } }
    val dislikesCount = remember(memories) { memories.count { it.category.equals("DISLIKE", true) } }
    val prefsCount = remember(memories) { memories.count { it.category.equals("PREFERENCE", true) } }
    val factsCount = remember(memories) { memories.count { it.category.equals("FACT", true) } }

    val filteredMemories = remember(memories, selectedFilter) {
        val key = selectedFilter.categoryKey
        if (key == null) memories
        else memories.filter { it.category.equals(key, ignoreCase = true) }
    }

    val filteredConversations = remember(conversations, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) conversations
        else conversations.filter { it.text.contains(q, ignoreCase = true) }
    }

    if (showAddDialog) {
        MemoryEditorDialog(
            title = "Add Memory",
            initialCategory = selectedFilter.categoryKey ?: "LIKE",
            initialContent = "",
            confirmLabel = "Save",
            onDismiss = { showAddDialog = false },
            onConfirm = { cat, text ->
                onAddMemory(cat, text)
                showAddDialog = false
            }
        )
    }

    editingMemory?.let { target ->
        MemoryEditorDialog(
            title = "Edit Memory",
            initialCategory = target.category.uppercase(),
            initialContent = target.content,
            confirmLabel = "Update",
            onDismiss = { editingMemory = null },
            onConfirm = { cat, text ->
                onUpdateMemory(
                    target.copy(
                        category = cat,
                        content = text,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                editingMemory = null
            }
        )
    }

    if (showClearConfirm) {
        val isConvTab = activeTab == MemorySubTab.CONVERSATIONS
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(if (isConvTab) "Clear Conversation History?" else "Clear All Memories?") },
            text = {
                Text(
                    if (isConvTab) {
                        "This removes all ${conversations.size} saved chats and timeline events from $assistantName's memory."
                    } else {
                        "This removes all ${memories.size} saved likes, dislikes, preferences, and facts."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isConvTab) onClearAllConversations() else onClearAllMemories()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_clear_memories_button")
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Memory",
                                style = MaterialTheme.typography.headlineLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "${memories.size} memories • ${conversations.size} chats • $activityCount activities • $scheduleCount schedules",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val showClear = (activeTab == MemorySubTab.MEMORIES && memories.isNotEmpty()) ||
                                (activeTab == MemorySubTab.CONVERSATIONS && conversations.isNotEmpty())
                            if (showClear) {
                                IconButton(
                                    onClick = { showClearConfirm = true },
                                    modifier = Modifier.testTag("clear_all_memories_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = "Clear list",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (activeTab == MemorySubTab.MEMORIES) {
                                Button(
                                    onClick = { showAddDialog = true },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.testTag("add_memory_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add")
                                }
                            }
                        }
                    }

                    // Segmented tab switcher: Memories | Conversations
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            MemoryTabPill(
                                label = if (memories.isNotEmpty()) "Memories (${memories.size})" else "Memories",
                                selected = activeTab == MemorySubTab.MEMORIES,
                                onClick = { activeTab = MemorySubTab.MEMORIES },
                                modifier = Modifier.weight(1f),
                                tag = "tab_memories"
                            )
                            MemoryTabPill(
                                label = if (conversations.isNotEmpty()) "History (${conversations.size})" else "History",
                                selected = activeTab == MemorySubTab.CONVERSATIONS,
                                onClick = { activeTab = MemorySubTab.CONVERSATIONS },
                                modifier = Modifier.weight(1f),
                                tag = "tab_conversations"
                            )
                        }
                    }

                    if (activeTab == MemorySubTab.MEMORIES) {
                        // Summary stats strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MemoryStatTile(
                                label = "Likes",
                                count = likesCount,
                                icon = Icons.Rounded.Favorite,
                                accent = MaterialTheme.colorScheme.primary,
                                selected = selectedFilter == MemoryFilter.LIKE,
                                onClick = {
                                    selectedFilter = if (selectedFilter == MemoryFilter.LIKE) MemoryFilter.ALL else MemoryFilter.LIKE
                                },
                                modifier = Modifier.weight(1f),
                                tag = "memory_stat_likes"
                            )
                            MemoryStatTile(
                                label = "Dislikes",
                                count = dislikesCount,
                                icon = Icons.Rounded.ThumbDown,
                                accent = MaterialTheme.colorScheme.error,
                                selected = selectedFilter == MemoryFilter.DISLIKE,
                                onClick = {
                                    selectedFilter = if (selectedFilter == MemoryFilter.DISLIKE) MemoryFilter.ALL else MemoryFilter.DISLIKE
                                },
                                modifier = Modifier.weight(1f),
                                tag = "memory_stat_dislikes"
                            )
                            MemoryStatTile(
                                label = "Prefs",
                                count = prefsCount,
                                icon = Icons.Rounded.Tune,
                                accent = MaterialTheme.colorScheme.secondary,
                                selected = selectedFilter == MemoryFilter.PREFERENCE,
                                onClick = {
                                    selectedFilter = if (selectedFilter == MemoryFilter.PREFERENCE) MemoryFilter.ALL else MemoryFilter.PREFERENCE
                                },
                                modifier = Modifier.weight(1f),
                                tag = "memory_stat_prefs"
                            )
                            MemoryStatTile(
                                label = "Facts",
                                count = factsCount,
                                icon = Icons.Rounded.Lightbulb,
                                accent = MaterialTheme.colorScheme.tertiary,
                                selected = selectedFilter == MemoryFilter.FACT,
                                onClick = {
                                    selectedFilter = if (selectedFilter == MemoryFilter.FACT) MemoryFilter.ALL else MemoryFilter.FACT
                                },
                                modifier = Modifier.weight(1f),
                                tag = "memory_stat_facts"
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(MemoryFilter.entries) { filter ->
                                FilterChip(
                                    selected = selectedFilter == filter,
                                    onClick = { selectedFilter = filter },
                                    label = { Text(filter.label) },
                                    modifier = Modifier.testTag("memory_filter_${filter.name.lowercase()}")
                                )
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search past conversations & events...") },
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotBlank()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.testTag("clear_conversation_search")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search"
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("conversation_search_input")
                        )
                    }
                }
            }

            if (activeTab == MemorySubTab.MEMORIES) {
                if (filteredMemories.isEmpty()) {
                    item(key = "empty_memories") {
                        EmptyMemoryCard(
                            assistantName = assistantName,
                            isFiltered = selectedFilter != MemoryFilter.ALL,
                            onAddClick = { showAddDialog = true }
                        )
                    }
                } else {
                    items(filteredMemories, key = { "mem_${it.id}" }) { memory ->
                        MemoryItemCard(
                            memory = memory,
                            onEdit = { editingMemory = memory },
                            onDelete = { onDeleteMemory(memory.id) }
                        )
                    }
                }
            } else {
                if (filteredConversations.isEmpty()) {
                    item(key = "empty_conversations") {
                        EmptyConversationsCard(
                            assistantName = assistantName,
                            isSearching = searchQuery.isNotBlank()
                        )
                    }
                } else {
                    items(filteredConversations, key = { "conv_${it.id}" }) { message ->
                        ConversationMessageCard(
                            message = message,
                            assistantName = assistantName,
                            onDelete = { onDeleteConversationMessage(message.id) }
                        )
                    }
                }
            }

            item(key = "spacer") { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun MemoryTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = modifier.testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ConversationMessageCard(
    message: ConversationMessageEntity,
    assistantName: String,
    onDelete: () -> Unit
) {
    val timeLabel = remember(message.timestampMs) {
        SimpleDateFormat("MMM d • h:mm a", Locale.getDefault()).format(Date(message.timestampMs))
    }

    when (message.role.uppercase()) {
        "USER" -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .testTag("conversation_item_${message.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "You",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = timeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_conv_${message.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete message",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        "ASSISTANT" -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .testTag("conversation_item_${message.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = assistantName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                message.relatedStatus?.let { status ->
                                    val badgeColor = when (status.uppercase()) {
                                        "FAILED" -> MaterialTheme.colorScheme.error
                                        "REMINDER" -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(50.dp),
                                        color = badgeColor.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = status.lowercase().replaceFirstChar { it.uppercase() },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeColor,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = timeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_conv_${message.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete message",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        else -> {
            val (icon, tint) = when (message.relatedStatus?.uppercase()) {
                "MEMORY" -> Icons.Rounded.Psychology to MaterialTheme.colorScheme.secondary
                "SCHEDULED" -> Icons.Rounded.Alarm to MaterialTheme.colorScheme.tertiary
                "STOPPED" -> Icons.Rounded.StopCircle to MaterialTheme.colorScheme.tertiary
                "FAILED" -> Icons.Rounded.ErrorOutline to MaterialTheme.colorScheme.error
                "REMINDER" -> Icons.Rounded.NotificationsActive to MaterialTheme.colorScheme.tertiary
                else -> Icons.Rounded.CheckCircle to MaterialTheme.colorScheme.primary
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = tint.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, tint.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("conversation_item_${message.id}")
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(17.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_conv_${message.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete event",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyConversationsCard(
    assistantName: String,
    isSearching: Boolean
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = if (isSearching) "No matching conversations" else "Conversation memory is ready",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isSearching) {
                    "Try a different keyword to search past chats and events."
                } else {
                    "Every voice chat, typed command, reply, memory update, and scheduled task with $assistantName is saved automatically so she remembers everything across days."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun MemoryStatTile(
    label: String,
    count: Int,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String
) {
    Surface(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MemoryItemCard(
    memory: UserMemoryEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val (icon, accent, label) = categoryVisuals(memory.category)
    val relativeTime = remember(memory.updatedAtMs) {
        DateUtils.getRelativeTimeSpanString(
            memory.updatedAtMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }
    val isAuto = memory.source.equals("AUTO", ignoreCase = true)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("memory_card_${memory.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = accent.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = if (isAuto) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (isAuto) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            Text(
                                text = if (isAuto) "Auto" else "You",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isAuto) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
                Text(
                    text = memory.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = relativeTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("edit_memory_${memory.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit memory",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_memory_${memory.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete memory",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyMemoryCard(
    assistantName: String,
    isFiltered: Boolean,
    onAddClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = if (isFiltered) "No memories in this category" else "Nothing remembered yet",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isFiltered) {
                    "Try another filter or add a new item below."
                } else {
                    "Just tell $assistantName what you like, dislike, or prefer — she will save it automatically and remember it forever."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onAddClick,
                modifier = Modifier.testTag("empty_add_memory_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add First Memory")
            }
        }
    }
}

@Composable
private fun MemoryEditorDialog(
    title: String,
    initialCategory: String,
    initialContent: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (category: String, content: String) -> Unit
) {
    var selectedCategory by remember { mutableStateOf(initialCategory.ifBlank { "LIKE" }) }
    var text by remember { mutableStateOf(initialContent) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(MEMORY_CATEGORIES) { (key, label) ->
                        FilterChip(
                            selected = selectedCategory == key,
                            onClick = { selectedCategory = key },
                            label = { Text(label) },
                            modifier = Modifier.testTag("memory_dialog_cat_${key.lowercase()}")
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("What should be remembered?") },
                    placeholder = { Text("e.g., I love biryani, I hate loud alarms") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_dialog_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedCategory, text.trim()) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("memory_dialog_save_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun categoryVisuals(category: String): Triple<ImageVector, Color, String> {
    return when (category.uppercase()) {
        "LIKE" -> Triple(Icons.Rounded.Favorite, MaterialTheme.colorScheme.primary, "Like")
        "DISLIKE" -> Triple(Icons.Rounded.ThumbDown, MaterialTheme.colorScheme.error, "Dislike")
        "PREFERENCE" -> Triple(Icons.Rounded.Tune, MaterialTheme.colorScheme.secondary, "Preference")
        else -> Triple(Icons.Rounded.Lightbulb, MaterialTheme.colorScheme.tertiary, "Fact")
    }
}
