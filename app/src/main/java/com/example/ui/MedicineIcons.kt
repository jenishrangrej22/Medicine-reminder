package com.example.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.data.DoseInstruction
import com.example.data.MedicineForm

fun iconForForm(form: MedicineForm): ImageVector = when (form) {
    MedicineForm.PILL -> Icons.Rounded.Medication
    MedicineForm.CAPSULE -> Icons.Rounded.MedicalServices
    MedicineForm.LIQUID -> Icons.Rounded.Science
    MedicineForm.INHALER -> Icons.Rounded.Air
    MedicineForm.INJECTION -> Icons.Rounded.Vaccines
    MedicineForm.OTHER -> Icons.Rounded.LocalDrink
}

fun iconForInstruction(instruction: DoseInstruction): ImageVector? = when (instruction) {
    DoseInstruction.NONE -> null
    DoseInstruction.BEFORE_FOOD -> Icons.Rounded.Restaurant
    DoseInstruction.AFTER_FOOD -> Icons.Rounded.Restaurant
    DoseInstruction.WITH_WATER -> Icons.Rounded.WaterDrop
    DoseInstruction.EMPTY_STOMACH -> Icons.Rounded.WaterDrop
}
