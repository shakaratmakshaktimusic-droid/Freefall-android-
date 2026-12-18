package ai.freefall.android.core

import java.text.Normalizer

/**
 * Port of src/freefall/decide/base.py and src/freefall/decide/local.py
 * Supports bounded typed decisions (`predicate`, `choice`, `score`),
 * homoglyph + zero-width normalization, multilingual risky stems, and safe offline fallback.
 */
enum class QuestionKind { PREDICATE, CHOICE, SCORE }

data class Question(
    val name: String,
    val kind: QuestionKind,
    val instructions: String,
    val options: List<String>? = null,
    val levels: Int? = null,
)

data class Answer(
    val name: String,
    val kind: QuestionKind,
    val probability: Double? = null,
    val choice: String? = null,
    val score: Double? = null,
    val latencyMs: Long = 0L,
    val backend: String = "",
)

class MalformedDecision(message: String) : RuntimeException(message)

interface Decider {
    val name: String
    suspend fun decide(
        questions: List<Question>,
        text: String = "",
        elements: List<AxElement> = emptyList(),
    ): List<Answer>
}

object DecisionQuestions {
    fun addressedToAgent() = Question(
        name = "addressed_to_agent",
        kind = QuestionKind.PREDICATE,
        instructions = "Is this transcript chunk a request or instruction addressed to the assistant?",
    )

    fun target(options: List<String>) = Question(
        name = "target",
        kind = QuestionKind.CHOICE,
        instructions = "Which candidate element did the user most likely mean?",
        options = options,
    )

    fun stepDone() = Question(
        name = "step_done",
        kind = QuestionKind.PREDICATE,
        instructions = "Looking at the current UI state, has the expected effect occurred?",
    )

    fun risk(levels: Int = 5) = Question(
        name = "risk",
        kind = QuestionKind.SCORE,
        instructions = "Is executing this action right now irreversible and high-risk (send, delete, pay, credential, uninstall)?",
        levels = levels,
    )
}

object LocalDecider : Decider {
    override val name: String = "local"

    private val invisibleRegex = Regex(
        "[\u00ad\u034f\u061c\u115f\u1160\u17b4\u17b5\u180b-\u180f\u200b-\u200f\u202a-\u202e\u2060-\u206f\u3164\ufe00-\ufe0f\ufeff\uffa0]"
    )

    // Cyrillic/Greek visual lookalikes mapped to Latin for spoofing protection
    private val confusables = mapOf(
        '\u0410' to 'A', '\u0430' to 'a', '\u0412' to 'B', '\u0435' to 'e', '\u0415' to 'E',
        '\u041a' to 'K', '\u043a' to 'k', '\u041c' to 'M', '\u041d' to 'H', '\u041e' to 'O',
        '\u043e' to 'o', '\u0420' to 'P', '\u0440' to 'p', '\u0421' to 'C', '\u0441' to 'c',
        '\u0422' to 'T', '\u0443' to 'y', '\u0425' to 'X', '\u0445' to 'x', '\u0405' to 'S',
        '\u0455' to 's', '\u0456' to 'i', '\u0406' to 'I', '\u0458' to 'j',
        '\u0391' to 'A', '\u03b1' to 'a', '\u0392' to 'B', '\u0395' to 'E', '\u039f' to 'O',
        '\u03bf' to 'o', '\u03a1' to 'P', '\u03a4' to 'T', '\u03a7' to 'X',
    )

    val riskyRegex = Regex(
        """\b(send(?:s|ing)?|sent|submit(?:s|ting)?|submissions?|repl(?:y|ies|ying)|forward(?:s|ing)?|""" +
            """publish(?:es|ing)?|post(?:s|ing)?|tweet(?:s|ing)?|delet(?:e|es|ing|ions?)|remov(?:e|es|ing|al)|""" +
            """eras(?:e|es|ing|ure)|trash(?:es|ing)?|empty(?:ing)?\s+(?:the\s+)?trash|permanently|""" +
            """uninstall(?:s|ing)?|format|rm\s+-rf|drop\s+table|buy(?:s|ing)?|purchas(?:e|es|ing)|pay(?:s|ing)?|""" +
            """payments?|upi|checkout|plac(?:e|es|ing)\s+(?:an?\s+|the\s+|your\s+)?orders?|order\s+now|transfer(?:s|ring)?|""" +
            """wires?|passwords?|passcodes?|passphrases?|otp|pin|cvv|credentials?|(?:api|secret|private)\s+keys?|""" +
            """unsubscrib(?:e|es|ing)|sign(?:s|ing)?[\s-]*in|log(?:s|ging)?[\s-]*in|logins?|resend(?:s|ing)?|""" +
            """cancel(?:s|ing|ling)?\s+(?:my\s+|the\s+|your\s+)?(?:subscriptions?|membership|plan|account|order))\b""",
        RegexOption.IGNORE_CASE
    )

    val riskyI18nPlain = Regex(
        "أرسل|ارسل|احذف|امسح|اشتر|ادفع|انشر|حذف|إرسال|ارسال|دفع|شراء|نشر|كلمة المرور|كلمة السر|" +
            "भेज|हटा|मिटा|डिलीट|खरीद|भुगतान|सबमिट|पासवर्ड|" +
            "发送|删除|购买|付款|支付|发布|转账|提交|登录|密码|" +
            "送信|削除|購入|支払|投稿|送金|提出|パスワード|" +
            "보내|전송|삭제|구매|결제|게시|송금|제출|비밀번호|" +
            "envía|enviar|borra|borrar|elimina|eliminar|paga|pagar|contraseña|" +
            "envoie|envoyer|supprimer|payer|mot de passe|" +
            "sende|senden|löschen|bezahlen|passwort",
        RegexOption.IGNORE_CASE
    )

    val backsOutRegex = Regex(
        """^(cancel|no|not now|don['’]?t\b.*|keep\b.*|close|back|dismiss|never mind|""" +
            """cancelar|cerrar|annuler|fermer|abbrechen|schließen|fechar|отмена|रद्द|取消|キャンセル|취소)$""",
        RegexOption.IGNORE_CASE
    )

    private val mildRegex = Regex("""\b(save|download|install|accept|allow|share|invite|reply|forward|close|quit)\b""", RegexOption.IGNORE_CASE)
    private val imperativeRegex = Regex(
        """\b(open|search|click|tap|go to|find|show|type|scroll|swipe|close|play|send|write|move|start|stop|back|home|recents)\b""",
        RegexOption.IGNORE_CASE
    )

    fun normalizeText(raw: String, mapConfusables: Boolean = false): String {
        val stripped = invisibleRegex.replace(raw, "")
        val nfkc = Normalizer.normalize(stripped, Normalizer.Form.NFKC)
        val collapsed = nfkc.replace(Regex("\\s+"), " ").trim()
        if (!mapConfusables) return collapsed
        return buildString(collapsed.length) {
            for (ch in collapsed) append(confusables[ch] ?: ch)
        }
    }

    fun readings(raw: String): List<String> {
        val a = normalizeText(raw, mapConfusables = false)
        val b = normalizeText(raw, mapConfusables = true)
        return if (a == b) listOf(a) else listOf(a, b)
    }

    fun isRisky(raw: String): Boolean =
        readings(raw).any { riskyRegex.containsMatchIn(it) || riskyI18nPlain.containsMatchIn(it) }

    fun isMild(raw: String): Boolean =
        readings(raw).any { mildRegex.containsMatchIn(it) }

    fun isBackOutButton(raw: String): Boolean =
        readings(raw).any { backsOutRegex.matches(it) }

    override suspend fun decide(
        questions: List<Question>,
        text: String,
        elements: List<AxElement>,
    ): List<Answer> {
        val t0 = System.currentTimeMillis()
        return questions.map { q ->
            when (q.name) {
                "risk" -> {
                    val levels = (q.levels ?: 5).coerceIn(2, 10)
                    val score = when {
                        isRisky(text) -> (levels - 1).toDouble()
                        isMild(text) -> (levels / 2.0)
                        else -> 0.0
                    }
                    Answer(q.name, q.kind, score = score, latencyMs = System.currentTimeMillis() - t0, backend = name)
                }
                "addressed_to_agent" -> {
                    val clean = normalizeText(text)
                    val addressed = clean.isNotEmpty() && (imperativeRegex.containsMatchIn(clean) || clean.split(' ').size <= 6)
                    Answer(q.name, q.kind, probability = if (addressed) 0.9 else 0.25, backend = name)
                }
                "step_done" -> {
                    Answer(q.name, q.kind, probability = if (elements.isNotEmpty()) 0.7 else 0.5, backend = name)
                }
                "target" -> {
                    val first = q.options?.firstOrNull()
                    Answer(q.name, q.kind, choice = first, backend = name)
                }
                else -> Answer(q.name, q.kind, probability = 0.5, backend = name)
            }
        }
    }
}
