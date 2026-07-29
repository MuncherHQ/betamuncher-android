package com.betamuncher.app.data.remote

/**
 * Loader for the cross-repo HMAC golden vector at `core/src/test/resources/sync-hmac-vector.json`.
 *
 * Deliberately the ONLY place these values appear in Kotlin. They were previously duplicated as
 * inline constants in a second test, which meant two copies that could drift from the JSON and
 * from each other — and secret scanning correctly flagged the hardcoded key, since a scanner
 * cannot tell a published test vector from a live credential by looking at it.
 *
 * A byte-identical copy of the fixture lives in betamuncher-web at
 * `src/lib/__fixtures__/sync-hmac-vector.json`; change both together or the contract they pin
 * stops being a contract.
 */
internal data class HmacVector(
    val signingKey: String,
    val signingKeyRawHex: String,
    val timestamp: String,
    val deviceId: String,
    val requestBody: String,
    val expectedSignature: String,
) {
    companion object {
        private const val RESOURCE = "/sync-hmac-vector.json"

        fun load(): HmacVector {
            val json = requireNotNull(
                HmacVector::class.java.getResourceAsStream(RESOURCE)
            ) { "Missing test resource $RESOURCE" }.use { it.readBytes().toString(Charsets.UTF_8) }

            return HmacVector(
                signingKey = json.stringField("signingKey"),
                signingKeyRawHex = json.stringField("signingKeyRawHex"),
                timestamp = json.stringField("timestamp"),
                deviceId = json.stringField("deviceId"),
                requestBody = json.stringField("requestBody"),
                expectedSignature = json.stringField("expectedSignature"),
            )
        }

        /**
         * Minimal string-field reader. `org.json` is stubbed out in plain JVM unit tests,
         * and the fixture is a flat object of string values, so a tiny reader keeps this
         * test dependency-free and Robolectric-free.
         */
        private fun String.stringField(key: String): String {
            val marker = "\"$key\""
            val keyIdx = indexOf(marker)
            require(keyIdx >= 0) { "Fixture is missing field \"$key\"" }
            val colonIdx = indexOf(':', keyIdx + marker.length)
            require(colonIdx >= 0) { "Fixture field \"$key\" has no value" }
            var i = indexOf('"', colonIdx + 1) + 1
            require(i > 0) { "Fixture field \"$key\" is not a string" }

            val sb = StringBuilder()
            while (i < length) {
                when (val c = this[i]) {
                    '\\' -> {
                        i++
                        when (val esc = this[i]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(substring(i + 1, i + 5).toInt(16).toChar())
                                i += 4
                            }
                            else -> sb.append(esc)
                        }
                        i++
                    }
                    '"' -> return sb.toString()
                    else -> {
                        sb.append(c)
                        i++
                    }
                }
            }
            error("Fixture field \"$key\" has an unterminated string value")
        }
    }
}
