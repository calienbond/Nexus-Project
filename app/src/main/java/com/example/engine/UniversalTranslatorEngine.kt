package com.example.engine

/**
 * Pure-Kotlin offline-first universal multi-language translator & prompt builder.
 *
 * Three zero-cost tiers (no paid APIs, never silently calls cloud services):
 *  1. Built-in offline phrasebook + Unicode-script/keyword language detector for
 *     8 core mesh, Wi-Fi, safety, and greeting phrases across 12 languages.
 *  2. Local GGUF translation prompt builder (routes open-ended text straight to
 *     the user's on-device model when one is loaded).
 *  3. Optional user-supplied self-hosted endpoint (LibreTranslate / Ollama / llama.cpp).
 *
 * Privacy: translated payloads are treated as PRIVATE. Full `GL1` mesh frames are
 * only emitted when encrypted with AES-256-GCM (`ENC1:...`) via a user passphrase;
 * otherwise `meshBroadcastAllowed` is false and the translation stays local.
 */
enum class SupportedLanguage(val code: String, val displayName: String) {
    AUTO("auto", "Auto"),
    EN("en", "English"),
    ES("es", "Spanish"),
    FR("fr", "French"),
    DE("de", "German"),
    PT("pt", "Portuguese"),
    IT("it", "Italian"),
    AR("ar", "Arabic"),
    HI("hi", "Hindi"),
    ZH("zh", "Chinese"),
    JA("ja", "Japanese"),
    RU("ru", "Russian"),
    SW("sw", "Swahili")
}

data class TranslationResult(
    val sourceLang: SupportedLanguage,
    val targetLang: SupportedLanguage,
    val originalText: String,
    val translatedText: String,
    val method: String,
    val gibberLinkFrame: String,
    val matchedOffline: Boolean,
    val offlineUnavailable: Boolean = false,
    val fallbackNote: String = "",
    val compactAcousticFrame: String = "",
    val meshBroadcastAllowed: Boolean = false
)

object UniversalTranslatorEngine {

    val OFFLINE_SUPPORTED_LANGUAGES: List<SupportedLanguage> =
        SupportedLanguage.entries.filter { it != SupportedLanguage.AUTO }

    private val PHRASEBOOK: Map<String, Map<SupportedLanguage, String>> = mapOf(
        "hello" to mapOf(
            SupportedLanguage.EN to "Hello",
            SupportedLanguage.ES to "Hola",
            SupportedLanguage.FR to "Bonjour",
            SupportedLanguage.DE to "Hallo",
            SupportedLanguage.PT to "Olá",
            SupportedLanguage.IT to "Ciao",
            SupportedLanguage.AR to "مرحبا",
            SupportedLanguage.HI to "नमस्ते",
            SupportedLanguage.ZH to "你好",
            SupportedLanguage.JA to "こんにちは",
            SupportedLanguage.RU to "Привет",
            SupportedLanguage.SW to "Habari"
        ),
        "free wifi" to mapOf(
            SupportedLanguage.EN to "Free Wi-Fi",
            SupportedLanguage.ES to "Wi-Fi gratis",
            SupportedLanguage.FR to "Wi-Fi gratuit",
            SupportedLanguage.DE to "Kostenloses WLAN",
            SupportedLanguage.PT to "Wi-Fi grátis",
            SupportedLanguage.IT to "Wi-Fi gratuito",
            SupportedLanguage.AR to "واي فاي مجاني",
            SupportedLanguage.HI to "मुफ़्त वाई-फ़ाई",
            SupportedLanguage.ZH to "免费Wi-Fi",
            SupportedLanguage.JA to "無料Wi-Fi",
            SupportedLanguage.RU to "Бесплатный Wi-Fi",
            SupportedLanguage.SW to "Wi-Fi ya bure"
        ),
        "help" to mapOf(
            SupportedLanguage.EN to "I need help",
            SupportedLanguage.ES to "Necesito ayuda",
            SupportedLanguage.FR to "J'ai besoin d'aide",
            SupportedLanguage.DE to "Ich brauche Hilfe",
            SupportedLanguage.PT to "Preciso de ajuda",
            SupportedLanguage.IT to "Ho bisogno di aiuto",
            SupportedLanguage.AR to "أحتاج إلى مساعدة",
            SupportedLanguage.HI to "मुझे मदद चाहिए",
            SupportedLanguage.ZH to "我需要帮助",
            SupportedLanguage.JA to "助けが必要です",
            SupportedLanguage.RU to "Мне нужна помощь",
            SupportedLanguage.SW to "Nahitaji msaada"
        ),
        "thank you" to mapOf(
            SupportedLanguage.EN to "Thank you",
            SupportedLanguage.ES to "Gracias",
            SupportedLanguage.FR to "Merci",
            SupportedLanguage.DE to "Danke",
            SupportedLanguage.PT to "Obrigado",
            SupportedLanguage.IT to "Grazie",
            SupportedLanguage.AR to "شكرا",
            SupportedLanguage.HI to "धन्यवाद",
            SupportedLanguage.ZH to "谢谢",
            SupportedLanguage.JA to "ありがとう",
            SupportedLanguage.RU to "Спасибо",
            SupportedLanguage.SW to "Asante"
        ),
        "connected" to mapOf(
            SupportedLanguage.EN to "Mesh connected",
            SupportedLanguage.ES to "Red conectada",
            SupportedLanguage.FR to "Réseau connecté",
            SupportedLanguage.DE to "Netz verbunden",
            SupportedLanguage.PT to "Rede conectada",
            SupportedLanguage.IT to "Rete connessa",
            SupportedLanguage.AR to "الشبكة متصلة",
            SupportedLanguage.HI to "नेटवर्क जुड़ा है",
            SupportedLanguage.ZH to "网格已连接",
            SupportedLanguage.JA to "メッシュ接続済み",
            SupportedLanguage.RU to "Сеть подключена",
            SupportedLanguage.SW to "Mtandao umeunganishwa"
        ),
        "no internet" to mapOf(
            SupportedLanguage.EN to "Local network only (no internet)",
            SupportedLanguage.ES to "Solo red local (sin internet)",
            SupportedLanguage.FR to "Réseau local uniquement (sans internet)",
            SupportedLanguage.DE to "Nur lokales Netz (kein Internet)",
            SupportedLanguage.PT to "Apenas rede local (sem internet)",
            SupportedLanguage.IT to "Solo rete locale (senza internet)",
            SupportedLanguage.AR to "شبكة محلية فقط (بدون إنترنت)",
            SupportedLanguage.HI to "केवल स्थानीय नेटवर्क (इंटरनेट नहीं)",
            SupportedLanguage.ZH to "仅本地网络（无互联网）",
            SupportedLanguage.JA to "ローカル接続のみ（ネットなし）",
            SupportedLanguage.RU to "Только локальная сеть (без интернета)",
            SupportedLanguage.SW to "Mtandao wa ndani tu (bila intaneti)"
        ),
        "safe" to mapOf(
            SupportedLanguage.EN to "I am safe",
            SupportedLanguage.ES to "Estoy a salvo",
            SupportedLanguage.FR to "Je suis en sécurité",
            SupportedLanguage.DE to "Ich bin in Sicherheit",
            SupportedLanguage.PT to "Estou seguro",
            SupportedLanguage.IT to "Sono al sicuro",
            SupportedLanguage.AR to "أنا بأمان",
            SupportedLanguage.HI to "मैं सुरक्षित हूँ",
            SupportedLanguage.ZH to "我安全",
            SupportedLanguage.JA to "無事です",
            SupportedLanguage.RU to "Я в безопасности",
            SupportedLanguage.SW to "Niko salama"
        ),
        "water" to mapOf(
            SupportedLanguage.EN to "Water",
            SupportedLanguage.ES to "Agua",
            SupportedLanguage.FR to "Eau",
            SupportedLanguage.DE to "Wasser",
            SupportedLanguage.PT to "Água",
            SupportedLanguage.IT to "Acqua",
            SupportedLanguage.AR to "ماء",
            SupportedLanguage.HI to "पानी",
            SupportedLanguage.ZH to "水",
            SupportedLanguage.JA to "水",
            SupportedLanguage.RU to "Вода",
            SupportedLanguage.SW to "Maji"
        ),
        "battery low" to mapOf(
            SupportedLanguage.EN to "Battery low",
            SupportedLanguage.ES to "Batería baja",
            SupportedLanguage.FR to "Batterie faible",
            SupportedLanguage.DE to "Akku schwach",
            SupportedLanguage.PT to "Bateria fraca",
            SupportedLanguage.IT to "Batteria scarica",
            SupportedLanguage.AR to "البطارية منخفضة",
            SupportedLanguage.HI to "बैटरी कम है",
            SupportedLanguage.ZH to "电量低",
            SupportedLanguage.JA to "バッテリー残量低下",
            SupportedLanguage.RU to "Низкий заряд",
            SupportedLanguage.SW to "Betri iko chini"
        ),
        "doctor" to mapOf(
            SupportedLanguage.EN to "Need a doctor",
            SupportedLanguage.ES to "Necesito un médico",
            SupportedLanguage.FR to "Besoin d'un médecin",
            SupportedLanguage.DE to "Ich brauche einen Arzt",
            SupportedLanguage.PT to "Preciso de um médico",
            SupportedLanguage.IT to "Serve un medico",
            SupportedLanguage.AR to "أحتاج طبيبا",
            SupportedLanguage.HI to "डॉक्टर की ज़रूरत है",
            SupportedLanguage.ZH to "需要医生",
            SupportedLanguage.JA to "医者が必要です",
            SupportedLanguage.RU to "Нужен врач",
            SupportedLanguage.SW to "Nahitaji daktari"
        ),
        "shelter" to mapOf(
            SupportedLanguage.EN to "Need shelter",
            SupportedLanguage.ES to "Necesito refugio",
            SupportedLanguage.FR to "Besoin d'un abri",
            SupportedLanguage.DE to "Ich brauche Schutz",
            SupportedLanguage.PT to "Preciso de abrigo",
            SupportedLanguage.IT to "Serve un riparo",
            SupportedLanguage.AR to "أحتاج إلى مأوى",
            SupportedLanguage.HI to "आश्रय चाहिए",
            SupportedLanguage.ZH to "需要庇护所",
            SupportedLanguage.JA to "避難所が必要です",
            SupportedLanguage.RU to "Нужно укрытие",
            SupportedLanguage.SW to "Nahitaji makazi"
        ),
        "power out" to mapOf(
            SupportedLanguage.EN to "Power is out",
            SupportedLanguage.ES to "Sin electricidad",
            SupportedLanguage.FR to "Coupure de courant",
            SupportedLanguage.DE to "Stromausfall",
            SupportedLanguage.PT to "Sem energia",
            SupportedLanguage.IT to "Manca la corrente",
            SupportedLanguage.AR to "انقطاع الكهرباء",
            SupportedLanguage.HI to "बिजली नहीं है",
            SupportedLanguage.ZH to "停电了",
            SupportedLanguage.JA to "停電中",
            SupportedLanguage.RU to "Нет электричества",
            SupportedLanguage.SW to "Umeme umekatika"
        ),
        "meet here" to mapOf(
            SupportedLanguage.EN to "Meet here",
            SupportedLanguage.ES to "Nos vemos aquí",
            SupportedLanguage.FR to "Retrouvons-nous ici",
            SupportedLanguage.DE to "Treffpunkt hier",
            SupportedLanguage.PT to "Encontre aqui",
            SupportedLanguage.IT to "Ci troviamo qui",
            SupportedLanguage.AR to "نلتقي هنا",
            SupportedLanguage.HI to "यहाँ मिलें",
            SupportedLanguage.ZH to "在这里集合",
            SupportedLanguage.JA to "ここに集合",
            SupportedLanguage.RU to "Встречаемся здесь",
            SupportedLanguage.SW to "Tukutane hapa"
        ),
        "stay calm" to mapOf(
            SupportedLanguage.EN to "Stay calm",
            SupportedLanguage.ES to "Mantén la calma",
            SupportedLanguage.FR to "Restez calme",
            SupportedLanguage.DE to "Bleib ruhig",
            SupportedLanguage.PT to "Fique calmo",
            SupportedLanguage.IT to "Stai calmo",
            SupportedLanguage.AR to "ابق هادئا",
            SupportedLanguage.HI to "शांत रहें",
            SupportedLanguage.ZH to "保持冷静",
            SupportedLanguage.JA to "落ち着いてください",
            SupportedLanguage.RU to "Сохраняйте спокойствие",
            SupportedLanguage.SW to "Tulia"
        ),
        "yes" to mapOf(
            SupportedLanguage.EN to "Yes",
            SupportedLanguage.ES to "Sí",
            SupportedLanguage.FR to "Oui",
            SupportedLanguage.DE to "Ja",
            SupportedLanguage.PT to "Sim",
            SupportedLanguage.IT to "Sì",
            SupportedLanguage.AR to "نعم",
            SupportedLanguage.HI to "हाँ",
            SupportedLanguage.ZH to "是",
            SupportedLanguage.JA to "はい",
            SupportedLanguage.RU to "Да",
            SupportedLanguage.SW to "Ndiyo"
        ),
        "no" to mapOf(
            SupportedLanguage.EN to "No",
            SupportedLanguage.ES to "No",
            SupportedLanguage.FR to "Non",
            SupportedLanguage.DE to "Nein",
            SupportedLanguage.PT to "Não",
            SupportedLanguage.IT to "No",
            SupportedLanguage.AR to "لا",
            SupportedLanguage.HI to "नहीं",
            SupportedLanguage.ZH to "不是",
            SupportedLanguage.JA to "いいえ",
            SupportedLanguage.RU to "Нет",
            SupportedLanguage.SW to "Hapana"
        ),
        "wait" to mapOf(
            SupportedLanguage.EN to "Please wait",
            SupportedLanguage.ES to "Espera por favor",
            SupportedLanguage.FR to "Veuillez patienter",
            SupportedLanguage.DE to "Bitte warten",
            SupportedLanguage.PT to "Por favor aguarde",
            SupportedLanguage.IT to "Per favore aspetta",
            SupportedLanguage.AR to "انتظر من فضلك",
            SupportedLanguage.HI to "कृपया प्रतीक्षा करें",
            SupportedLanguage.ZH to "请等待",
            SupportedLanguage.JA to "お待ちください",
            SupportedLanguage.RU to "Подождите",
            SupportedLanguage.SW to "Tafadhali subiri"
        ),
        "follow me" to mapOf(
            SupportedLanguage.EN to "Follow me",
            SupportedLanguage.ES to "Sígueme",
            SupportedLanguage.FR to "Suivez-moi",
            SupportedLanguage.DE to "Folge mir",
            SupportedLanguage.PT to "Siga-me",
            SupportedLanguage.IT to "Seguimi",
            SupportedLanguage.AR to "اتبعني",
            SupportedLanguage.HI to "मेरे पीछे आओ",
            SupportedLanguage.ZH to "跟我来",
            SupportedLanguage.JA to "ついてきて",
            SupportedLanguage.RU to "Следуйте за мной",
            SupportedLanguage.SW to "Nifuate"
        ),
        "food" to mapOf(
            SupportedLanguage.EN to "Food",
            SupportedLanguage.ES to "Comida",
            SupportedLanguage.FR to "Nourriture",
            SupportedLanguage.DE to "Essen",
            SupportedLanguage.PT to "Comida",
            SupportedLanguage.IT to "Cibo",
            SupportedLanguage.AR to "طعام",
            SupportedLanguage.HI to "भोजन",
            SupportedLanguage.ZH to "食物",
            SupportedLanguage.JA to "食料",
            SupportedLanguage.RU to "Еда",
            SupportedLanguage.SW to "Chakula"
        ),
        "radio on" to mapOf(
            SupportedLanguage.EN to "Radio active",
            SupportedLanguage.ES to "Radio activa",
            SupportedLanguage.FR to "Radio active",
            SupportedLanguage.DE to "Funk aktiv",
            SupportedLanguage.PT to "Rádio ativo",
            SupportedLanguage.IT to "Radio attiva",
            SupportedLanguage.AR to "الراديو نشط",
            SupportedLanguage.HI to "रेडियो सक्रिय है",
            SupportedLanguage.ZH to "电台已开启",
            SupportedLanguage.JA to "ラジオ有効",
            SupportedLanguage.RU to "Радио активно",
            SupportedLanguage.SW to "Redio iko hewani"
        )
    )

    val OFFLINE_PHRASE_COUNT: Int = PHRASEBOOK.size

    /** Lightweight offline language detector based on Unicode scripts & common tokens. */
    fun detectLanguage(text: String): SupportedLanguage {
        val clean = text.trim()
        if (clean.isEmpty()) return SupportedLanguage.EN
        if (clean.any { it in '\u0600'..'\u06FF' }) return SupportedLanguage.AR
        if (clean.any { it in '\u0900'..'\u097F' }) return SupportedLanguage.HI
        if (clean.any { it in '\u3040'..'\u30FF' }) return SupportedLanguage.JA
        if (clean.any { it in '\u4E00'..'\u9FFF' }) return SupportedLanguage.ZH
        if (clean.any { it in '\u0400'..'\u04FF' }) return SupportedLanguage.RU
        val lower = clean.lowercase()
        PHRASEBOOK.values.forEach { entry ->
            entry.forEach { (lang, phrase) ->
                if (lower == phrase.lowercase()) return lang
            }
        }
        return when {
            lower.contains("hola") || lower.contains("gracias") || lower.contains("ayuda") -> SupportedLanguage.ES
            lower.contains("bonjour") || lower.contains("merci") || lower.contains("besoin") -> SupportedLanguage.FR
            lower.contains("hallo") || lower.contains("danke") || lower.contains("hilfe") -> SupportedLanguage.DE
            lower.contains("olá") || lower.contains("obrigado") || lower.contains("ajuda") -> SupportedLanguage.PT
            lower.contains("ciao") || lower.contains("grazie") || lower.contains("aiuto") -> SupportedLanguage.IT
            lower.contains("habari") || lower.contains("asante") || lower.contains("msaada") -> SupportedLanguage.SW
            else -> SupportedLanguage.EN
        }
    }

    /**
     * Translates offline via the built-in 12-language phrasebook (any source -> target pair).
     * When no offline match exists, keeps the original text verbatim and marks
     * `offlineUnavailable = true` with a clear fallback note — never calls cloud APIs.
     *
     * Privacy: `gibberLinkFrame` (mesh broadcast frame) is encrypted via AES-256-GCM when
     * [passphrase] is set. When blank, `meshBroadcastAllowed` is `false` so callers never
     * accidentally broadcast translated plaintext.
     */
    fun translateOffline(
        text: String,
        source: SupportedLanguage,
        target: SupportedLanguage,
        nodeIdSeed: String,
        passphrase: String = "",
        seq: Int = 1
    ): TranslationResult {
        val clean = text.trim()
        val resolvedSource = if (source == SupportedLanguage.AUTO) detectLanguage(clean) else source
        val resolvedTarget = if (target == SupportedLanguage.AUTO) SupportedLanguage.EN else target
        val lower = clean.lowercase().trimEnd('.', '!', '?')

        val matchedEntry = PHRASEBOOK.entries.firstOrNull { (key, values) ->
            key == lower || values.values.any { it.lowercase() == lower }
        }?.value

        val translatedValue = matchedEntry?.get(resolvedTarget)
        val sameLang = resolvedSource == resolvedTarget
        val matched = translatedValue != null || sameLang
        val unavailable = !matched

        val translated = when {
            translatedValue != null -> translatedValue
            sameLang -> clean
            else -> clean
        }

        val method = when {
            translatedValue != null -> "Offline Phrasebook"
            sameLang -> "Same Language (no change)"
            else -> "Translation unavailable offline"
        }
        val fallbackNote = if (unavailable) {
            "Translation unavailable offline for this phrase (${resolvedSource.displayName} → ${resolvedTarget.displayName}). Showing original text; load a local GGUF model or self-hosted LibreTranslate for open-ended text."
        } else ""

        val canBroadcastMesh = passphrase.isNotBlank()
        val meshFrame = if (canBroadcastMesh) {
            GibberLinkProtocol.encodeFrame(
                mode = GibberLinkProtocol.Mode.TRANSLATE,
                nodeIdSeed = nodeIdSeed,
                langPair = "${resolvedSource.code}>${resolvedTarget.code}",
                payload = translated,
                passphrase = passphrase,
                seq = seq
            )
        } else ""

        val compactFrame = GibberLinkProtocol.encodeCompactAcousticFrame(
            mode = GibberLinkProtocol.Mode.TRANSLATE,
            nodeIdSeed = nodeIdSeed,
            langPair = "${resolvedSource.code}>${resolvedTarget.code}",
            payload = if (unavailable) clean else translated,
            seq = seq
        )

        return TranslationResult(
            sourceLang = resolvedSource,
            targetLang = resolvedTarget,
            originalText = clean,
            translatedText = translated,
            method = method,
            gibberLinkFrame = meshFrame,
            matchedOffline = matched,
            offlineUnavailable = unavailable,
            fallbackNote = fallbackNote,
            compactAcousticFrame = compactFrame,
            meshBroadcastAllowed = canBroadcastMesh
        )
    }

    /** Returns all 12 offline translations for a matched phrasebook entry, or empty if unlisted. */
    fun translateToAllLanguages(text: String): Map<SupportedLanguage, String> {
        val lower = text.trim().lowercase().trimEnd('.', '!', '?')
        if (lower.isEmpty()) return emptyMap()
        return PHRASEBOOK.entries.firstOrNull { (key, values) ->
            key == lower || values.values.any { it.lowercase() == lower }
        }?.value ?: emptyMap()
    }

    /** Formats a zero-cost prompt for the user's loaded local GGUF slot. */
    fun buildLocalGgufTranslationPrompt(
        text: String,
        source: SupportedLanguage,
        target: SupportedLanguage
    ): String {
        val srcName = if (source == SupportedLanguage.AUTO) "detected language" else source.displayName
        val dstName = if (target == SupportedLanguage.AUTO) "English" else target.displayName
        return "Translate the following text from $srcName to $dstName. Respond with ONLY the translation:\n\n${text.trim()}"
    }
}
