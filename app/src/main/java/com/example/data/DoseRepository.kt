package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class DoseRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to continue.")
        check(uid == expectedUserId) { "Signed-in account changed; please try again." }
        return uid
    }

    private fun medicinesRef(userId: String) =
        db.collection("users").document(userId).collection("medicines")

    private fun doseLogsRef(userId: String) =
        db.collection("users").document(userId).collection("doseLogs")

    fun observeMedicines(userId: String): Flow<List<Medicine>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/medicines"
        emitAll(
            medicinesRef(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Medicine::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedWith(compareBy({ it.minutesSinceMidnight() }, { it.name.lowercase() }))
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDoseLogsForRange(
        userId: String,
        startDateKey: String,
        endDateKey: String,
    ): Flow<List<DoseLog>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/doseLogs"
        emitAll(
            doseLogsRef(userId)
                .whereGreaterThanOrEqualTo("dateKey", startDateKey)
                .whereLessThanOrEqualTo("dateKey", endDateKey)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DoseLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveMedicine(
        userId: String,
        medicineId: String?,
        name: String,
        dosage: String,
        hour: Long,
        minute: Long,
        ampm: String,
        days: List<String>,
        type: String,
        instruction: String,
        enabled: Boolean,
    ): Result<String> {
        var docPath = "users/$userId/medicines"
        return try {
            val uid = requireUserId(userId)
            val cleanName = name.trim()
            val cleanDosage = dosage.trim()
            val orderedDays = DAY_NAMES.filter { it in days }

            require(cleanName.length in 1..100) { "Medicine name must be 1 to 100 characters." }
            require(cleanDosage.length in 1..100) { "Dosage detail must be 1 to 100 characters." }
            require(hour in 1L..12L) { "Hour must be between 1 and 12." }
            require(minute in 0L..59L) { "Minute must be between 0 and 59." }
            require(ampm in PERIOD_OPTIONS) { "Period must be AM or PM." }
            require(orderedDays.isNotEmpty() && orderedDays.size <= 7) {
                "Select at least one day."
            }
            require(type in MedicineForm.allWireNames) { "Invalid medicine form." }
            require(instruction in DoseInstruction.allWireNames) { "Invalid instruction." }

            if (medicineId.isNullOrBlank()) {
                val docRef = medicinesRef(uid).document()
                docPath = docRef.path
                val payload = mapOf(
                    "userId" to uid,
                    "name" to cleanName,
                    "dosage" to cleanDosage,
                    "hour" to hour,
                    "minute" to minute,
                    "ampm" to ampm,
                    "days" to orderedDays,
                    "type" to type,
                    "instruction" to instruction,
                    "enabled" to enabled,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
                Result.success(docRef.id)
            } else {
                val docRef = medicinesRef(uid).document(medicineId)
                docPath = docRef.path
                val updates = mapOf(
                    "name" to cleanName,
                    "dosage" to cleanDosage,
                    "hour" to hour,
                    "minute" to minute,
                    "ampm" to ampm,
                    "days" to orderedDays,
                    "type" to type,
                    "instruction" to instruction,
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updates).await()
                Result.success(medicineId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (medicineId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE,
                docPath,
            )
            Result.failure(e)
        }
    }

    suspend fun toggleMedicineEnabled(
        userId: String,
        medicineId: String,
        enabled: Boolean,
    ): Result<Unit> {
        var docPath = "users/$userId/medicines/$medicineId"
        return try {
            val uid = requireUserId(userId)
            require(medicineId.isNotBlank()) { "Medicine ID cannot be blank." }
            val docRef = medicinesRef(uid).document(medicineId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp(),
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

    suspend fun deleteMedicine(userId: String, medicineId: String): Result<Unit> {
        var docPath = "users/$userId/medicines/$medicineId"
        return try {
            val uid = requireUserId(userId)
            require(medicineId.isNotBlank()) { "Medicine ID cannot be blank." }
            val docRef = medicinesRef(uid).document(medicineId)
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

    suspend fun setDoseStatus(
        userId: String,
        medicineId: String,
        dateKey: String,
        status: String?,
    ): Result<Unit> {
        val logId = "${medicineId}_${dateKey}"
        var docPath = "users/$userId/doseLogs/$logId"
        return try {
            val uid = requireUserId(userId)
            require(medicineId.isNotBlank()) { "Medicine ID cannot be blank." }
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid date key format." }
            val docRef = doseLogsRef(uid).document(logId)
            docPath = docRef.path

            if (status == null) {
                docRef.delete().await()
                return Result.success(Unit)
            }
            require(status == DoseStatus.TAKEN || status == DoseStatus.SKIPPED) {
                "Invalid dose status."
            }

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "status" to status,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "medicineId" to medicineId,
                    "dateKey" to dateKey,
                    "status" to status,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private companion object {
        val DATE_KEY_REGEX = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    }
}
