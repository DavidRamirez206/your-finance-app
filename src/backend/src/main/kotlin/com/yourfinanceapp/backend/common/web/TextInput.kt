package com.yourfinanceapp.backend.common.web

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.Module
import com.fasterxml.jackson.databind.deser.std.StringDeserializer
import com.fasterxml.jackson.databind.module.SimpleModule
import java.text.Normalizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * BR-XCT-019, BR-XCT-020 (DEC-133): every text read from a JSON body is NFC, whatever path it takes
 * afterwards, and a text with U+0000 is refused as a bad request (400) before it reaches PostgreSQL, which
 * cannot store it and would answer with an error. The rules check the rest of each text.
 */
@Configuration
class TextInput {
    @Bean
    fun textInputModule(): Module = SimpleModule("text-input").addDeserializer(String::class.java, Deserializer)

    object Deserializer : StringDeserializer() {
        private fun readResolve(): Any = Deserializer

        override fun deserialize(p: JsonParser, ctxt: DeserializationContext): String? {
            val text = super.deserialize(p, ctxt) ?: return null
            if (text.indexOf('\u0000') >= 0) {
                return ctxt.handleWeirdStringValue(String::class.java, text, "null character") as String?
            }
            return normalize(text)
        }

        fun normalize(text: String): String =
            if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) text else Normalizer.normalize(text, Normalizer.Form.NFC)
    }
}
