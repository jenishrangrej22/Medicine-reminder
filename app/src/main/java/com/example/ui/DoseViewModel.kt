package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DAY_NAMES
import com.example.data.DateKeys
import com.example.data.DoseLog
import com.example.data.DoseRepository
import com.example.data.DoseStatus
import com.example.data.Medicine
import com.example.data.MedicineDraft
import com.example.data.MedicineForm
import com.example.data.DoseInstruction
import com.example.data.UiState
import com.example.reminders.DoseReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab {
    SCHEDULE,
    PRESCRIPTIONS,
}

data class FormValidationState(
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class DoseViewModel(
    private val repository: DoseRepository,
    private val currentUserId: String,
    private val reminderScheduler: DoseReminderScheduler,
) : ViewModel() {

    private val _selectedDateKey = MutableStateFlow(DateKeys.todayKey())
    val selectedDateKey: StateFlow<String> = _selectedDateKey.asStateFlow()

    private val _activeTab = MutableStateFlow(AppTab.SCHEDULE)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _editingDraft = MutableStateFlow<MedicineDraft?>(null)
    val editingDraft: StateFlow<MedicineDraft?> = _editingDraft.asStateFlow()

    private val _formState = MutableStateFlow(FormValidationState())
    val formState: StateFlow<FormValidationState> = _formState.asStateFlow()

    private val _pendingDelete = MutableStateFlow<Medicine?>(null)
    val pendingDelete: StateFlow<Medicine?> = _pendingDelete.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val weekDateKeys: StateFlow<List<String>> = _selectedDateKey
        .map { center -> DateKeys.weekWindowAround(center) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = DateKeys.weekWindowAround(DateKeys.todayKey()),
        )

    val medicinesState: StateFlow<UiState<List<Medicine>>> = repository
        .observeMedicines(currentUserId)
        .onEach { meds ->
            reminderScheduler.syncReminders(meds)
        }
        .map<List<Medicine>, UiState<List<Medicine>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing medicines", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load prescriptions."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    val weekLogsState: StateFlow<UiState<Map<String, String>>> = weekDateKeys
        .flatMapLatest { keys ->
            val startKey = keys.firstOrNull() ?: DateKeys.todayKey()
            val endKey = keys.lastOrNull() ?: DateKeys.todayKey()
            repository.observeDoseLogsForRange(currentUserId, startKey, endKey)
                .map { logs ->
                    logs.associate { "${it.medicineId}_${it.dateKey}" to it.status }
                }
        }
        .map<Map<String, String>, UiState<Map<String, String>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing dose logs", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load dose history."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    fun selectDate(dateKey: String) {
        _selectedDateKey.value = dateKey
    }

    fun selectTab(tab: AppTab) {
        _activeTab.value = tab
    }

    fun openNewMedicineSheet() {
        _formState.value = FormValidationState()
        _editingDraft.value = MedicineDraft(
            days = setOf(DateKeys.dayShortName(_selectedDateKey.value)),
        )
    }

    fun openEditMedicineSheet(medicine: Medicine) {
        _formState.value = FormValidationState()
        _editingDraft.value = MedicineDraft(
            id = medicine.id,
            name = medicine.name,
            dosage = medicine.dosage,
            hourText = medicine.hour.toString(),
            minuteText = medicine.minute.toString().padStart(2, '0'),
            ampm = if (medicine.ampm == "PM") "PM" else "AM",
            days = medicine.days.toSet(),
            type = medicine.type,
            instruction = medicine.instruction,
            enabled = medicine.enabled,
        )
    }

    fun closeMedicineSheet() {
        _editingDraft.value = null
        _formState.value = FormValidationState()
    }

    fun updateDraft(transform: (MedicineDraft) -> MedicineDraft) {
        _editingDraft.update { current -> current?.let(transform) }
        if (_formState.value.errorMessage != null) {
            _formState.update { it.copy(errorMessage = null) }
        }
    }

    fun saveDraft() {
        val draft = _editingDraft.value ?: return
        val name = draft.name.trim()
        val dosage = draft.dosage.trim()
        val hour = draft.hourText.trim().toLongOrNull()
        val minute = draft.minuteText.trim().toLongOrNull()

        val validationError = when {
            name.isEmpty() || name.length > 100 ->
                "Please enter a valid medicine name (1–100 characters)."
            dosage.isEmpty() || dosage.length > 100 ->
                "Please enter dosage details (1–100 characters)."
            hour == null || hour !in 1L..12L || minute == null || minute !in 0L..59L ->
                "Enter a valid hour (1–12) and minute (0–59)."
            draft.days.isEmpty() ->
                "Please select at least one day."
            draft.type !in MedicineForm.allWireNames ->
                "Please select a valid medicine form."
            draft.instruction !in DoseInstruction.allWireNames ->
                "Please select a valid instruction."
            else -> null
        }

        if (validationError != null) {
            _formState.value = FormValidationState(isSaving = false, errorMessage = validationError)
            return
        }

        val orderedDays = DAY_NAMES.filter { it in draft.days }
        _formState.value = FormValidationState(isSaving = true)

        viewModelScope.launch {
            val result = repository.saveMedicine(
                userId = currentUserId,
                medicineId = draft.id,
                name = name,
                dosage = dosage,
                hour = hour!!,
                minute = minute!!,
                ampm = if (draft.ampm == "PM") "PM" else "AM",
                days = orderedDays,
                type = draft.type,
                instruction = draft.instruction,
                enabled = draft.enabled,
            )
            result.onSuccess {
                _formState.value = FormValidationState()
                _editingDraft.value = null
                _events.tryEmit(
                    if (draft.id == null) "Prescription saved" else "Prescription updated"
                )
            }.onFailure { err ->
                _formState.value = FormValidationState(
                    isSaving = false,
                    errorMessage = err.localizedMessage ?: "Failed to save prescription.",
                )
            }
        }
    }

    fun toggleMedicineEnabled(medicine: Medicine, enabled: Boolean) {
        viewModelScope.launch {
            val result = repository.toggleMedicineEnabled(currentUserId, medicine.id, enabled)
            result.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Could not update reminder status.")
            }
        }
    }

    fun requestDeleteMedicine(medicine: Medicine) {
        _pendingDelete.value = medicine
    }

    fun cancelDeleteMedicine() {
        _pendingDelete.value = null
    }

    fun confirmDeleteMedicine() {
        val med = _pendingDelete.value ?: return
        _pendingDelete.value = null
        viewModelScope.launch {
            val result = repository.deleteMedicine(currentUserId, med.id)
            result.onSuccess {
                reminderScheduler.cancelReminder(med.id)
                _events.tryEmit("${med.name} deleted")
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Could not delete prescription.")
            }
        }
    }

    fun setDoseStatus(medicine: Medicine, targetStatus: String) {
        val dateKey = _selectedDateKey.value
        val currentMap = (weekLogsState.value as? UiState.Success)?.data.orEmpty()
        val existingStatus = currentMap["${medicine.id}_${dateKey}"]
        // Tapping the already-active status clears it cleanly
        val newStatus = if (existingStatus == targetStatus) null else targetStatus

        viewModelScope.launch {
            val result = repository.setDoseStatus(
                userId = currentUserId,
                medicineId = medicine.id,
                dateKey = dateKey,
                status = newStatus,
            )
            result.onSuccess {
                val message = when (newStatus) {
                    DoseStatus.TAKEN -> "${medicine.name} marked taken"
                    DoseStatus.SKIPPED -> "${medicine.name} marked skipped"
                    else -> "${medicine.name} status cleared"
                }
                _events.tryEmit(message)
            }.onFailure { err ->
                _events.tryEmit(err.localizedMessage ?: "Could not update dose status.")
            }
        }
    }

    fun onBeforeSignOut() {
        reminderScheduler.clearAllReminders()
    }

    private companion object {
        const val TAG = "DoseVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
