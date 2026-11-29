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

data class ParsedOfferData(
    val offerValue: String? = null,
    val ratePerKm: String? = null,
    val pickupDistance: String? = null,
    val tripDistance: String? = null,
    val pickupTime: String? = null,
    val tripTime: String? = null,
    val origin: String? = null,
    val destination: String? = null,
    val parsedCount: Int = 0,
    val missingFieldReasons: List<MissingFieldReason> = defaultMissingReasons()
) {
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
    private val currencyRegex = Regex("""R\$\s*\d{1,4}(?:[.,]\d{2})?""", RegexOption.IGNORE_CASE)
    private val perUnitCurrencyRegex = Regex("""R\$\s*\d+(?:[.,]\d{1,2})?\s*/\s*(?:km|h|min)""", RegexOption.IGNORE_CASE)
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

    fun parseFromRawLines(lines: List<String>): ParsedOfferData {
        val cleanLines = lines
            .map { it.replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (cleanLines.isEmpty()) {
            return ParsedOfferData()
        }

        var offerValue: String? = null
        var offerNumericBrl: Double? = null
        val distances = mutableListOf<Pair<String, String>>() // (formatted, contextLine)
        val durations = mutableListOf<Pair<String, String>>()
        val addressCandidates = mutableListOf<String>()

        for (line in cleanLines) {
            // 1. Monetary offer value (ignore R$/km or R$/h unit rates)
            if (offerValue == null) {
                val strippedLine = perUnitCurrencyRegex.replace(line, "")
                val match = currencyRegex.find(strippedLine)
                if (match != null) {
                    val raw = match.value.replace(Regex("\\s+"), " ").trim()
                    offerValue = raw
                    offerNumericBrl = raw
                        .replace("R$", "", ignoreCase = true)
                        .trim()
                        .replace(".", "")
                        .replace(",", ".")
                        .toDoubleOrNull()
                }
            }

            // 2. Distances (km / m)
            distanceRegex.findAll(line).forEach { m ->
                val valueStr = m.groupValues[1]
                val unit = m.groupValues[2].lowercase()
                distances += "$valueStr $unit" to line
            }

            // 3. Durations (min / h min)
            durationRegex.findAll(line).forEach { m ->
                val formatted = m.value.replace(Regex("\\s+"), " ").trim()
                durations += formatted to line
            }

            // 4. Address candidates
            val looksLikeExplicitOriginOrDest = line.startsWith("Embarque", ignoreCase = true) ||
                line.startsWith("Origem", ignoreCase = true) ||
                line.startsWith("Destino", ignoreCase = true) ||
                line.startsWith("Desembarque", ignoreCase = true)
            val isAddress = addressPrefixRegex.matches(line) ||
                (addressKeywordRegex.containsMatchIn(line) && line.length >= 8 && !currencyRegex.containsMatchIn(line)) ||
                (looksLikeExplicitOriginOrDest && line.length >= 10)
            if (isAddress) {
                val sanitized = line
                    .removePrefix("Embarque:")
                    .removePrefix("Origem:")
                    .removePrefix("Destino:")
                    .removePrefix("Desembarque:")
                    .trim()
                if (sanitized.isNotEmpty() && sanitized !in addressCandidates) {
                    addressCandidates += sanitized
                }
            }
        }

        // Assign pickup vs trip distance using context keywords first, then Uber order (pickup -> trip)
        var pickupDistance: String? = null
        var tripDistance: String? = null
        val remainingDistances = mutableListOf<String>()
        for ((dist, ctx) in distances) {
            val lower = ctx.lowercase()
            when {
                pickupDistance == null && (lower.contains("embarque") || lower.contains("até você") || lower.contains("retirada")) ->
                    pickupDistance = dist
                tripDistance == null && (lower.contains("viagem") || lower.contains("corrida") || lower.contains("destino")) ->
                    tripDistance = dist
                else -> remainingDistances += dist
            }
        }
        for (dist in remainingDistances) {
            if (pickupDistance == null) {
                pickupDistance = dist
            } else if (tripDistance == null) {
                tripDistance = dist
            }
        }

        // Assign pickup vs trip duration
        var pickupTime: String? = null
        var tripTime: String? = null
        val remainingDurations = mutableListOf<String>()
        for ((dur, ctx) in durations) {
            val lower = ctx.lowercase()
            when {
                pickupTime == null && (lower.contains("embarque") || lower.contains("até você") || lower.contains("retirada")) ->
                    pickupTime = dur
                tripTime == null && (lower.contains("viagem") || lower.contains("corrida") || lower.contains("destino")) ->
                    tripTime = dur
                else -> remainingDurations += dur
            }
        }
        for (dur in remainingDurations) {
            if (pickupTime == null) {
                pickupTime = dur
            } else if (tripTime == null) {
                tripTime = dur
            }
        }

        val origin = addressCandidates.getOrNull(0)
        val destination = addressCandidates.getOrNull(1)

        // Derived R$/km if trip distance (or total) is in km
        val tripKm = tripDistance?.let { parseKmValue(it) }
        val ratePerKm = if (offerNumericBrl != null && tripKm != null && tripKm > 0.05) {
            String.format("R$ %.2f/km", offerNumericBrl / tripKm).replace('.', ',')
        } else null

        val fields = listOf(offerValue, pickupDistance, tripDistance, pickupTime, tripTime, origin, destination)
        val parsedCount = fields.count { it != null }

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
            pickupDistance = pickupDistance,
            tripDistance = tripDistance,
            pickupTime = pickupTime,
            tripTime = tripTime,
            origin = origin,
            destination = destination,
            parsedCount = parsedCount,
            missingFieldReasons = missing
        )
    }

    fun parseFromNodes(nodes: List<RawNodeInfo>): ParsedOfferData {
        val lines = nodes.flatMap { it.bestReadableStrings() }
        return parseFromRawLines(lines)
    }

    private fun parseKmValue(formattedDist: String): Double? {
        val parts = formattedDist.trim().split(" ")
        if (parts.size < 2) return null
        val num = parts[0].replace(",", ".").toDoubleOrNull() ?: return null
        return when (parts[1].lowercase()) {
            "km" -> num
            "m" -> num / 1000.0
            else -> null
        }
    }
}
