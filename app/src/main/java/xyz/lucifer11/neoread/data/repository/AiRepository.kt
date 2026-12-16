package xyz.lucifer11.neoread.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.lucifer11.neoread.data.db.NeoReadDatabase
import xyz.lucifer11.neoread.data.model.ChatMessage
import xyz.lucifer11.neoread.data.model.ChatSession
import java.util.UUID

class AiRepository(private val db: NeoReadDatabase) {

    suspend fun getSessions(documentId: String? = null): List<ChatSession> = withContext(Dispatchers.IO) {
        db.getChatSessions(documentId)
    }

    suspend fun createSession(documentId: String?, title: String): ChatSession = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val session = ChatSession(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            title = title,
            createdAt = now,
            updatedAt = now
        )
        db.upsertChatSession(session)
        session
    }

    suspend fun renameSession(sessionId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val clean = newTitle.trim()
        if (clean.isNotEmpty()) {
            db.renameChatSession(sessionId, clean)
        }
    }

    suspend fun deleteSession(sessionId: String) = withContext(Dispatchers.IO) {
        db.deleteChatSession(sessionId)
    }

    suspend fun getMessages(sessionId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        db.getChatMessages(sessionId)
    }

    suspend fun appendMessage(
        sessionId: String,
        role: String,
        content: String,
        modelUsed: String = ""
    ): ChatMessage = withContext(Dispatchers.IO) {
        val msg = ChatMessage(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = role,
            content = content,
            modelUsed = modelUsed,
            createdAt = System.currentTimeMillis()
        )
        db.insertChatMessage(msg)
        msg
    }
}
