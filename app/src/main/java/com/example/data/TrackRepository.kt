package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class TrackRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to access your Wavecraft tracks.")
    }

    fun observeTracks(): Flow<List<SongTrack>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/tracks"
        emitAll(
            db.collection("users").document(uid).collection("tracks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SongTrack::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveTrack(track: SongTrack): Result<SongTrack> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tracks"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("tracks").document()
            docPath = docRef.path
            val payload = track.toCreateMap(ownerUid = uid)
            docRef.set(payload).await()
            Result.success(track.copy(id = docRef.id, userId = uid))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(trackId: String, favorite: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tracks/$trackId"
        return try {
            val uid = requireUserId()
            require(trackId.isNotBlank()) { "Track ID must not be blank." }
            val docRef = db.collection("users").document(uid).collection("tracks").document(trackId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "favorite" to favorite,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTitle(trackId: String, newTitle: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tracks/$trackId"
        return try {
            val uid = requireUserId()
            val safeTitle = newTitle.trim().take(SongTrack.MAX_TITLE_LEN)
            require(trackId.isNotBlank() && safeTitle.isNotEmpty()) { "Title cannot be empty." }
            val docRef = db.collection("users").document(uid).collection("tracks").document(trackId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to safeTitle,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSections(trackId: String, sections: List<TrackSection>): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tracks/$trackId"
        return try {
            val uid = requireUserId()
            require(trackId.isNotBlank()) { "Track ID must not be blank." }
            val sectionMaps = sections.take(SongTrack.MAX_SECTIONS).map { section ->
                mapOf(
                    "name" to section.name.trim().ifBlank { "Section" }.take(60),
                    "lyrics" to section.lyrics.trim().take(SongTrack.MAX_LYRICS_LEN),
                    "chords" to section.chords.take(8).map { it.trim().take(24) },
                    "bars" to section.bars.coerceIn(1L, 32L),
                    "energy" to section.energy.coerceIn(0.1, 1.0),
                    "melodyNotes" to section.melodyNotes.take(32).map { it.coerceIn(0L, 108L) }
                )
            }
            val docRef = db.collection("users").document(uid).collection("tracks").document(trackId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "sections" to sectionMaps,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTrack(trackId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/tracks/$trackId"
        return try {
            val uid = requireUserId()
            require(trackId.isNotBlank()) { "Track ID must not be blank." }
            val docRef = db.collection("users").document(uid).collection("tracks").document(trackId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
