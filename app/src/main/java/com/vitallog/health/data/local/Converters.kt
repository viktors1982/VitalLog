package com.vitallog.health.data.local

import androidx.room.TypeConverter
import com.vitallog.health.data.model.BodyPosture
import com.vitallog.health.data.model.DataSourceType
import com.vitallog.health.data.model.HrvProtocol
import com.vitallog.health.data.model.MedicalVaultCategory
import com.vitallog.health.data.model.VitalType

class Converters {
    @TypeConverter
    fun fromVitalType(value: VitalType): String = value.name

    @TypeConverter
    fun toVitalType(raw: String): VitalType =
        VitalType.entries.firstOrNull { it.name == raw } ?: VitalType.RESTING_HR

    @TypeConverter
    fun fromDataSourceType(value: DataSourceType): String = value.name

    @TypeConverter
    fun toDataSourceType(raw: String): DataSourceType =
        DataSourceType.entries.firstOrNull { it.name == raw } ?: DataSourceType.MANUAL

    @TypeConverter
    fun fromHrvProtocol(value: HrvProtocol): String = value.name

    @TypeConverter
    fun toHrvProtocol(raw: String): HrvProtocol =
        HrvProtocol.entries.firstOrNull { it.name == raw } ?: HrvProtocol.MORNING_READINESS

    @TypeConverter
    fun fromBodyPosture(value: BodyPosture): String = value.name

    @TypeConverter
    fun toBodyPosture(raw: String): BodyPosture =
        BodyPosture.entries.firstOrNull { it.name == raw } ?: BodyPosture.SUPINE

    @TypeConverter
    fun fromVaultCategory(value: MedicalVaultCategory): String = value.name

    @TypeConverter
    fun toVaultCategory(raw: String): MedicalVaultCategory =
        MedicalVaultCategory.entries.firstOrNull { it.name == raw } ?: MedicalVaultCategory.CLINICAL_NOTE
}
