package com.vitallog.health.domain

import com.vitallog.health.data.local.LabResultEntity
import com.vitallog.health.data.model.BiologicalSex
import com.vitallog.health.data.model.LabFlag

data class BiomarkerSpec(
    val code: String,
    val displayName: String,
    val panel: String,
    val unit: String,
    val refLowMale: Float,
    val refHighMale: Float,
    val refLowFemale: Float = refLowMale,
    val refHighFemale: Float = refHighMale,
    val criticalLow: Float? = null,
    val criticalHigh: Float? = null
) {
    fun refLow(sex: BiologicalSex): Float = when (sex) {
        BiologicalSex.FEMALE -> refLowFemale
        else -> refLowMale
    }

    fun refHigh(sex: BiologicalSex): Float = when (sex) {
        BiologicalSex.FEMALE -> refHighFemale
        else -> refHighMale
    }
}

data class EvaluatedLabResult(
    val entity: LabResultEntity,
    val flag: LabFlag,
    val effectiveLow: Float?,
    val effectiveHigh: Float?,
    val deltaFromPrevious: Float?
)

data class DerivedLabRatio(
    val code: String,
    val displayName: String,
    val value: Float,
    val unit: String,
    val referenceNote: String,
    val flag: LabFlag
)

/**
 * Offline Clinical Lab Biomarker Reference Catalog & Longitudinal Flagging Engine.
 * Covers 25 standard metabolic, lipid, inflammatory, hematology, thyroid, vitamin & renal markers.
 */
object LabBiomarkerEngine {

    val catalog: List<BiomarkerSpec> = listOf(
        BiomarkerSpec("HBA1C", "HbA1c", "Metabolic", "%", 4.0f, 5.6f, criticalHigh = 8.5f),
        BiomarkerSpec("GLUCOSE_FAST", "Fasting Glucose", "Metabolic", "mmol/L", 3.9f, 5.5f, criticalLow = 2.8f, criticalHigh = 11.1f),
        BiomarkerSpec("INSULIN_FAST", "Fasting Insulin", "Metabolic", "mIU/L", 2.0f, 10.0f),
        BiomarkerSpec("CHOL_TOTAL", "Total Cholesterol", "Lipids", "mmol/L", 3.1f, 5.2f),
        BiomarkerSpec("LDL", "LDL Cholesterol", "Lipids", "mmol/L", 0.0f, 3.0f, criticalHigh = 4.9f),
        BiomarkerSpec("HDL", "HDL Cholesterol", "Lipids", "mmol/L", 1.0f, 2.5f, refLowFemale = 1.2f, refHighFemale = 2.7f),
        BiomarkerSpec("TRIGLYCERIDES", "Triglycerides", "Lipids", "mmol/L", 0.0f, 1.7f, criticalHigh = 5.6f),
        BiomarkerSpec("APOB", "Apolipoprotein B", "Lipids", "g/L", 0.4f, 0.9f),
        BiomarkerSpec("HS_CRP", "hs-CRP", "Inflammation", "mg/L", 0.0f, 1.0f, criticalHigh = 10.0f),
        BiomarkerSpec("FERRITIN", "Ferritin", "Iron / Blood", "µg/L", 30f, 300f, refLowFemale = 20f, refHighFemale = 180f, criticalLow = 10f, criticalHigh = 1000f),
        BiomarkerSpec("HEMOGLOBIN", "Hemoglobin", "Iron / Blood", "g/L", 135f, 175f, refLowFemale = 120f, refHighFemale = 155f, criticalLow = 80f, criticalHigh = 200f),
        BiomarkerSpec("HEMATOCRIT", "Hematocrit", "Iron / Blood", "%", 40f, 52f, refLowFemale = 36f, refHighFemale = 46f),
        BiomarkerSpec("VIT_D", "Vitamin D (25-OH)", "Vitamins", "ng/mL", 30f, 80f, criticalLow = 12f, criticalHigh = 150f),
        BiomarkerSpec("VIT_B12", "Vitamin B12", "Vitamins", "pg/mL", 300f, 900f, criticalLow = 150f),
        BiomarkerSpec("FOLATE", "Folate (B9)", "Vitamins", "ng/mL", 4.0f, 20.0f),
        BiomarkerSpec("TSH", "TSH", "Thyroid", "mIU/L", 0.4f, 4.0f, criticalLow = 0.05f, criticalHigh = 10.0f),
        BiomarkerSpec("FREE_T4", "Free T4", "Thyroid", "pmol/L", 12.0f, 22.0f),
        BiomarkerSpec("CREATININE", "Creatinine", "Renal", "µmol/L", 62f, 106f, refLowFemale = 44f, refHighFemale = 80f),
        BiomarkerSpec("EGFR", "eGFR", "Renal", "mL/min", 90f, 150f, criticalLow = 30f),
        BiomarkerSpec("ALT", "ALT (ALAT)", "Liver", "U/L", 0f, 41f, refLowFemale = 0f, refHighFemale = 33f, criticalHigh = 150f),
        BiomarkerSpec("AST", "AST (ASAT)", "Liver", "U/L", 0f, 40f, refLowFemale = 0f, refHighFemale = 32f, criticalHigh = 150f),
        BiomarkerSpec("URIC_ACID", "Uric Acid", "Metabolic", "µmol/L", 200f, 420f, refLowFemale = 140f, refHighFemale = 340f),
        BiomarkerSpec("POTASSIUM", "Potassium (K+)", "Electrolytes", "mmol/L", 3.5f, 5.1f, criticalLow = 2.8f, criticalHigh = 6.0f),
        BiomarkerSpec("SODIUM", "Sodium (Na+)", "Electrolytes", "mmol/L", 136f, 145f, criticalLow = 125f, criticalHigh = 155f),
        BiomarkerSpec("TESTOSTERONE", "Total Testosterone", "Hormones", "nmol/L", 10.0f, 32.0f, refLowFemale = 0.4f, refHighFemale = 2.0f),
        BiomarkerSpec("CORTISOL_AM", "Morning Cortisol", "Hormones", "nmol/L", 140f, 690f)
    )

    fun findSpec(code: String): BiomarkerSpec? =
        catalog.firstOrNull { it.code.equals(code, ignoreCase = true) }

    fun evaluateFlag(
        value: Float,
        low: Float?,
        high: Float?,
        criticalLow: Float? = null,
        criticalHigh: Float? = null
    ): LabFlag {
        if (!value.isFinite()) return LabFlag.BORDERLINE
        if (criticalLow != null && value <= criticalLow) return LabFlag.CRITICAL_LOW
        if (criticalHigh != null && value >= criticalHigh) return LabFlag.CRITICAL_HIGH
        if (low != null && value < low) return LabFlag.LOW
        if (high != null && value > high) return LabFlag.HIGH
        if (low != null && high != null && high > low) {
            val span = high - low
            val margin = span * 0.08f
            val nearLow = low > 0f && value <= low + margin
            val nearHigh = value >= high - margin
            if (nearLow || nearHigh) return LabFlag.BORDERLINE
        }
        return LabFlag.OPTIMAL
    }

    fun evaluateAll(
        results: List<LabResultEntity>,
        sex: BiologicalSex
    ): List<EvaluatedLabResult> {
        val sortedDesc = results.sortedByDescending { it.testedAtMs }
        val byCode = sortedDesc.groupBy { it.biomarkerCode.uppercase() }
        return sortedDesc.map { item ->
            val spec = findSpec(item.biomarkerCode)
            val low = item.refLow ?: spec?.refLow(sex)
            val high = item.refHigh ?: spec?.refHigh(sex)
            val flag = evaluateFlag(
                value = item.value,
                low = low,
                high = high,
                criticalLow = spec?.criticalLow,
                criticalHigh = spec?.criticalHigh
            )
            val sameCode = byCode[item.biomarkerCode.uppercase()].orEmpty()
            val idx = sameCode.indexOfFirst { it.id == item.id && it.testedAtMs == item.testedAtMs }
            val prev = if (idx >= 0 && idx + 1 < sameCode.size) sameCode[idx + 1] else null
            EvaluatedLabResult(
                entity = item,
                flag = flag,
                effectiveLow = low,
                effectiveHigh = high,
                deltaFromPrevious = prev?.let { item.value - it.value }
            )
        }
    }

    /**
     * Computes clinically validated cardiometabolic & hepatic derived indices from latest matching biomarkers:
     * - HOMA-IR = (Fasting Glucose mmol/L * Fasting Insulin mIU/L) / 22.5
     * - TG / HDL-C atherogenic ratio (mmol/L)
     * - Non-HDL Cholesterol = Total Cholesterol - HDL-C (mmol/L)
     * - TC / HDL-C cardiovascular risk ratio
     * - AST / ALT (De Ritis) hepatic ratio
     */
    fun computeDerivedRatios(results: List<LabResultEntity>): List<DerivedLabRatio> {
        if (results.isEmpty()) return emptyList()
        val latestByCode = results
            .groupBy { it.biomarkerCode.trim().uppercase() }
            .mapValues { (_, items) ->
                items.maxWith(compareBy<LabResultEntity> { it.testedAtMs }.thenBy { it.id })
            }

        val out = mutableListOf<DerivedLabRatio>()

        val glucose = latestByCode["GLUCOSE_FAST"]?.value?.takeIf { it.isFinite() && it > 0f }
        val insulin = latestByCode["INSULIN_FAST"]?.value?.takeIf { it.isFinite() && it > 0f }
        if (glucose != null && insulin != null) {
            val homaIr = (glucose * insulin) / 22.5f
            val flag = when {
                homaIr >= 2.9f -> LabFlag.HIGH
                homaIr >= 2.0f -> LabFlag.BORDERLINE
                else -> LabFlag.OPTIMAL
            }
            out.add(DerivedLabRatio("HOMA_IR", "HOMA-IR", homaIr, "index", "<2.0 optimal", flag))
        }

        val tg = latestByCode["TRIGLYCERIDES"]?.value?.takeIf { it.isFinite() && it > 0f }
        val hdl = latestByCode["HDL"]?.value?.takeIf { it.isFinite() && it > 0.1f }
        val tc = latestByCode["CHOL_TOTAL"]?.value?.takeIf { it.isFinite() && it > 0f }

        if (tg != null && hdl != null) {
            val tgHdl = tg / hdl
            val flag = when {
                tgHdl > 1.74f -> LabFlag.HIGH
                tgHdl >= 0.87f -> LabFlag.BORDERLINE
                else -> LabFlag.OPTIMAL
            }
            out.add(DerivedLabRatio("TG_HDL", "TG / HDL-C", tgHdl, "ratio", "<0.87 optimal", flag))
        }

        if (tc != null && hdl != null && tc >= hdl) {
            val nonHdl = tc - hdl
            val nonHdlFlag = when {
                nonHdl > 4.1f -> LabFlag.HIGH
                nonHdl >= 3.4f -> LabFlag.BORDERLINE
                else -> LabFlag.OPTIMAL
            }
            out.add(DerivedLabRatio("NON_HDL", "Non-HDL Chol.", nonHdl, "mmol/L", "<3.4 optimal", nonHdlFlag))

            val tcHdl = tc / hdl
            val tcHdlFlag = when {
                tcHdl > 5.0f -> LabFlag.HIGH
                tcHdl >= 4.0f -> LabFlag.BORDERLINE
                else -> LabFlag.OPTIMAL
            }
            out.add(DerivedLabRatio("TC_HDL", "TC / HDL-C", tcHdl, "ratio", "<4.0 optimal", tcHdlFlag))
        }

        val ast = latestByCode["AST"]?.value?.takeIf { it.isFinite() && it > 0f }
        val alt = latestByCode["ALT"]?.value?.takeIf { it.isFinite() && it > 0.1f }
        if (ast != null && alt != null) {
            val deRitis = ast / alt
            val flag = when {
                deRitis > 2.0f -> LabFlag.HIGH
                deRitis < 0.8f || deRitis > 1.2f -> LabFlag.BORDERLINE
                else -> LabFlag.OPTIMAL
            }
            out.add(DerivedLabRatio("AST_ALT", "AST / ALT (De Ritis)", deRitis, "ratio", "0.8–1.2 optimal", flag))
        }

        return out
    }
}
