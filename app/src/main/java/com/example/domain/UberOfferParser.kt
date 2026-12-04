package com.example.domain

data class RawNodeInfo(
    val text: String?,
    val contentDescription: String?,
    val hintText: String? = null,
    val stateDescription: String? = null,
    val paneTitle: String? = null,
    val viewIdResourceName: String? = null,
    val className: String? = null,
    val depth: Int = 0,
    val isVisibleToUser: Boolean = true
) {
    fun bestReadableStrings(): List<String> = buildList {
        text?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        contentDescription?.trim()?.takeIf { it.isNotEmpty() && it != text?.trim() }?.let { add(it) }
        hintText?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        stateDescription?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        paneTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
    }

    fun formatIdentifierLine(): String {
        val idPart = viewIdResourceName?.substringAfterLast('/') ?: "sem-id"
        val classPart = className?.substringAfterLast('.') ?: "View"
        val visPart = if (isVisibleToUser) "vis" else "oculta"
        return "$idPart | $classPart | prof=$depth | $visPart"
    }
}

data class MissingFieldReason(
    val fieldName: String,
    val reason: String
)

enum class OfferSource(val displayName: String) {
    ACCESSIBILITY("Acessibilidade"),
    LOCAL_OCR("OCR Local"),
    MANUAL("Entrada manual")
}

data class ParsedOfferData(
    val offerValue: String? = null,
    val ratePerKm: String? = null,
    val additionalValue: String? = null,
    val serviceCategory: String? = null,
    val pickupDistance: String? = null,
    val tripDistance: String? = null,
    val pickupTime: String? = null,
    val tripTime: String? = null,
    val origin: String? = null,
    val destination: String? = null,
    val parsedCount: Int = 0,
    val missingFieldReasons: List<MissingFieldReason> = defaultMissingReasons(),
    val source: OfferSource = OfferSource.ACCESSIBILITY,
    val ratePerKmIsDerived: Boolean = false
) {
    val isValidOffer: Boolean
        get() = offerValue != null

    companion object {
        fun defaultMissingReasons(): List<MissingFieldReason> = listOf(
            MissingFieldReason("Valor da oferta", "Nenhum valor monetário identificado"),
            MissingFieldReason("Distância até embarque", "Nenhuma distância encontrada"),
            MissingFieldReason("Distância da viagem", "Nenhuma distância encontrada"),
            MissingFieldReason("Tempo até embarque", "Nenhum tempo identificado"),
            MissingFieldReason("Tempo da viagem", "Nenhum tempo identificado"),
            MissingFieldReason("Origem", "Endereço/referência de embarque não disponível"),
            MissingFieldReason("Destino", "Endereço/referência de desembarque não disponível")
        )
    }
}

object UberOfferParser {
    private val currencyRegex = Regex(
        """R\s*\$\s*((?:\d{1,3}(?:\.\d{3})+|\d{1,4})(?:[.,]\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val perUnitCurrencyRegex = Regex(
        """(?:est\.?\s*(?:de\s*)?)?(R\s*\$\s*\d{1,3}(?:\.\d{3})*(?:[.,]\d{1,2})?)\s*/\s*(km|h|min)\b""",
        RegexOption.IGNORE_CASE
    )
    private val additionalCurrencyRegex = Regex(
        """\+\s*(R\s*\$\s*\d{1,3}(?:\.\d{3})*(?:[.,]\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val categoryRegex = Regex("""\b(Uber\s*Black|Uber\s*X|Exclusivo|Black)\b""", RegexOption.IGNORE_CASE)
    private val distanceRegex = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)\b""", RegexOption.IGNORE_CASE)
    private val durationRegex = Regex("""(?:(\d+)\s*h(?:ora)?s?\s*)?(\d+)\s*min(?:uto)?s?""", RegexOption.IGNORE_CASE)
    private val addressPrefixRegex = Regex(
        """^(?:Rua|R\.|Av\.?|Avenida|Rod\.?|Rodovia|Estrada|Estr\.|Al\.?|Alameda|Praça|Pç\.|Travessa|Tv\.|Largo|Via|Aeroporto|Terminal|Shopping|Estação)\b.*""",
        RegexOption.IGNORE_CASE
    )
    private val addressKeywordRegex = Regex(
        """\b(?:Rua|Av\.|Avenida|Rodovia|Estrada|Alameda|Praça|Travessa|Bairro|Centro|Aeroporto|Terminal|Shopping)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strict gate: map pins, surge labels and isolated prices are not offers.
     * Require an explicit trip-card action plus a monetary amount and at least
     * one trip metric (distance or duration) in the accessible card content.
     */
    fun hasOfferContext(nodes: List<RawNodeInfo>): Boolean {
        val visibleText = nodes.asSequence()
            .filter { it.isVisibleToUser }
            .flatMap { it.bestReadableStrings().asSequence() }
            .joinToString(" ")
            .lowercase()

        val hasAction = listOf(
            "aceitar viagem",
            "deslize para aceitar",
            "aceitar",
            "recusar viagem",
            "recusar"
        ).any { visibleText.contains(it) }

        val hasCurrency = Regex("""r\\s*\\$\\s*\\d""", RegexOption.IGNORE_CASE)
            .containsMatchIn(visibleText)
        val hasTripMetric = Regex("""\\d+(?:[.,]\\d+)?\\s*(?:km|m|min|h)\\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(visibleText)

        return hasAction && hasCurrency && hasTripMetric
    }

    fun parseFromRawLines(
        lines: List<String>,
        source: OfferSource = OfferSource.ACCESSIBILITY
    ): ParsedOfferData {
        val cleanLines = lines
            .map { it.replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (cleanLines.isEmpty()) {
            return ParsedOfferData(source = source)
        }

        var offerValue: String? = null
        var offerNumericBrl: Double? = null
        var explicitRatePerKm: String? = null
        var additionalValue: String? = null
        var serviceCategory: String? = null
        val distances = mutableListOf<Pair<String, String>>()
        val durations = mutableListOf<Pair<String, String>>()
        val addressCandidates = mutableListOf<String>()

        for (line in cleanLines) {
            if (serviceCategory == null) {
                val categoryMatch = categoryRegex.find(line)?.value
                serviceCategory = categoryMatch?.let(::canonicalCategory)
            }

            if (additionalValue == null) {
                val match = additionalCurrencyRegex.find(line)
                if (match != null) additionalValue = "+${formatCurrency(match.groupValues[1])}"
            }

            if (explicitRatePerKm == null) {
                val match = perUnitCurrencyRegex.find(line)
                if (match != null && match.groupValues[2].equals("km", ignoreCase = true)) {
                    explicitRatePerKm = "${formatCurrency(match.groupValues[1])}/km"
                }
            }

            // Total excludes explicit rates and +R$ extras, which are parsed separately.
            if (offerValue == null) {
                val strippedLine = perUnitCurrencyRegex.replace(line, "")
                    .let { additionalCurrencyRegex.replace(it, "") }
                val match = currencyRegex.find(strippedLine)
                if (match != null) {
                    val normalized = normalizeBrlNumber(match.groupValues[1])
                    offerValue = "R$ $normalized"
                    offerNumericBrl = normalized.replace(".", "").replace(",", ".").toDoubleOrNull()
                }
            }

            distanceRegex.findAll(line).forEach { match ->
                distances += "${match.groupValues[1]} ${match.groupValues[2].lowercase()}" to line
            }

            durationRegex.findAll(line).forEach { match ->
                durations += match.value.replace(Regex("\\s+"), " ").trim() to line
            }

            val explicitLabel = line.startsWith("Embarque", ignoreCase = true) ||
                line.startsWith("Origem", ignoreCase = true) ||
                line.startsWith("Destino", ignoreCase = true) ||
                line.startsWith("Desembarque", ignoreCase = true)
            val isAddress = addressPrefixRegex.matches(line) ||
                (addressKeywordRegex.containsMatchIn(line) && line.length >= 8 && !currencyRegex.containsMatchIn(line)) ||
                (explicitLabel && line.length >= 10)
            if (isAddress) {
                val sanitized = line.replace(Regex("^(Embarque|Origem|Destino|Desembarque)\\s*:?\\s*", RegexOption.IGNORE_CASE), "").trim()
                if (sanitized.isNotEmpty() && sanitized !in addressCandidates) addressCandidates += sanitized
            }
        }

        var pickupDistance: String? = null
        var tripDistance: String? = null
        val remainingDistances = mutableListOf<String>()
        for ((distance, context) in distances) {
            val lower = context.lowercase()
            when {
                pickupDistance == null && (lower.contains("embarque") || lower.contains("até você") || lower.contains("retirada")) -> pickupDistance = distance
                tripDistance == null && (lower.contains("viagem") || lower.contains("corrida") || lower.contains("destino")) -> tripDistance = distance
                else -> remainingDistances += distance
            }
        }
        for (distance in remainingDistances) {
            if (pickupDistance == null) pickupDistance = distance else if (tripDistance == null) tripDistance = distance
        }

        var pickupTime: String? = null
        var tripTime: String? = null
        val remainingDurations = mutableListOf<String>()
        for ((duration, context) in durations) {
            val lower = context.lowercase()
            when {
                pickupTime == null && (lower.contains("embarque") || lower.contains("até você") || lower.contains("retirada")) -> pickupTime = duration
                tripTime == null && (lower.contains("viagem") || lower.contains("corrida") || lower.contains("destino")) -> tripTime = duration
                else -> remainingDurations += duration
            }
        }
        for (duration in remainingDurations) {
            if (pickupTime == null) pickupTime = duration else if (tripTime == null) tripTime = duration
        }

        val origin = addressCandidates.getOrNull(0)
        val destination = addressCandidates.getOrNull(1)
        val tripKm = tripDistance?.let(::parseKmValue)
        val derivedRate = if (explicitRatePerKm == null && offerNumericBrl != null && tripKm != null && tripKm > 0.05) {
            String.format("R$ %.2f/km", offerNumericBrl / tripKm).replace('.', ',')
        } else null
        val ratePerKm = explicitRatePerKm ?: derivedRate

        val coreFields = listOf(offerValue, pickupDistance, tripDistance, pickupTime, tripTime, origin, destination)
        val parsedCount = coreFields.count { it != null }
        val missing = buildList {
            if (offerValue == null) add(MissingFieldReason("Valor da oferta", "Nenhum valor monetário identificado"))
            if (pickupDistance == null) add(MissingFieldReason("Distância até embarque", "Nenhuma distância encontrada"))
            if (tripDistance == null) add(MissingFieldReason("Distância da viagem", "Nenhuma distância encontrada"))
            if (pickupTime == null) add(MissingFieldReason("Tempo até embarque", "Nenhum tempo identificado"))
            if (tripTime == null) add(MissingFieldReason("Tempo da viagem", "Nenhum tempo identificado"))
            if (origin == null) add(MissingFieldReason("Origem", "Endereço/referência de embarque não disponível"))
            if (destination == null) add(MissingFieldReason("Destino", "Endereço/referência de desembarque não disponível"))
        }

        return ParsedOfferData(
            offerValue = offerValue,
            ratePerKm = ratePerKm,
            additionalValue = additionalValue,
            serviceCategory = serviceCategory,
            pickupDistance = pickupDistance,
            tripDistance = tripDistance,
            pickupTime = pickupTime,
            tripTime = tripTime,
            origin = origin,
            destination = destination,
            parsedCount = parsedCount,
            missingFieldReasons = missing,
            source = source,
            ratePerKmIsDerived = explicitRatePerKm == null && derivedRate != null
        )
    }

    fun parseFromNodes(
        nodes: List<RawNodeInfo>,
        source: OfferSource = OfferSource.ACCESSIBILITY
    ): ParsedOfferData = parseFromRawLines(nodes.flatMap { it.bestReadableStrings() }, source)

    private fun canonicalCategory(value: String): String = when (value.lowercase().replace(" ", "")) {
        "uberx" -> "UberX"
        "uberblack" -> "Uber Black"
        "exclusivo" -> "Exclusivo"
        "black" -> "Black"
        else -> value.trim()
    }

    private fun formatCurrency(raw: String): String {
        val amount = normalizeBrlNumber(raw.replace(Regex("R\\s*\\$", RegexOption.IGNORE_CASE), "").trim())
        return "R$ $amount"
    }

    private fun normalizeBrlNumber(raw: String): String {
        val compact = raw.replace(" ", "")
        if (compact.contains(',')) {
            val parts = compact.split(',', limit = 2)
            return parts[0].replace(".", "") + "," + parts.getOrElse(1) { "" }
        }
        if (compact.contains('.')) {
            val parts = compact.split('.')
            val decimalDigits = parts.last().length
            return if (decimalDigits in 1..2) {
                parts.dropLast(1).joinToString("") + "," + parts.last()
            } else {
                parts.joinToString("")
            }
        }
        return compact
    }

    private fun parseKmValue(formattedDistance: String): Double? {
        val parts = formattedDistance.trim().split(" ")
        if (parts.size < 2) return null
        val number = parts[0].replace(",", ".").toDoubleOrNull() ?: return null
        return when (parts[1].lowercase()) {
            "km" -> number
            "m" -> number / 1000.0
            else -> null
        }
    }
}
