package ai.freefall.android

import ai.freefall.android.brain.StreamGuard
import ai.freefall.android.core.*
import ai.freefall.android.net.isLocalLoopbackEndpoint
import ai.freefall.android.net.OfflineRulePlannerProvider
import ai.freefall.android.net.PlanChunk
import ai.freefall.android.net.PlanRequest
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class FreefallCoreTests {
    @Test
    fun onlyExactLoopbackHostsAreTreatedAsLocalProviderEndpoints() {
        assertTrue(isLocalLoopbackEndpoint("http://localhost:11434/v1/chat/completions"))
        assertTrue(isLocalLoopbackEndpoint("http://127.0.0.1:1234/v1/chat/completions"))
        assertTrue(isLocalLoopbackEndpoint("http://10.0.2.2:11434/v1/chat/completions"))
        assertFalse(isLocalLoopbackEndpoint("https://localhost.attacker.example/v1"))
        assertFalse(isLocalLoopbackEndpoint("https://attacker.example/path/localhost"))
        assertFalse(isLocalLoopbackEndpoint("ftp://localhost/file"))
    }

    @Test
    fun privateModeBlocksAllRemoteProvidersAndFailsClosedWithoutTarget() {
        assertFalse(PrivacyPolicy.canUseRemoteProvider(privateMode = true))
        assertTrue(PrivacyPolicy.canUseRemoteProvider(privateMode = false))
        assertFalse(PrivacyPolicy.canTransmitScreenshotToCloud(privateMode = true))
        assertTrue(PrivacyPolicy.canTransmitScreenshotToCloud(privateMode = false))
        assertFalse(PrivacyPolicy.canCaptureApp(privateMode = true, allowedPackage = null, activePackage = "com.example.app"))
        assertFalse(PrivacyPolicy.canCaptureApp(privateMode = true, allowedPackage = "com.example.target", activePackage = "com.example.other"))
        assertTrue(PrivacyPolicy.canCaptureApp(privateMode = true, allowedPackage = "com.example.target", activePackage = "com.example.target"))
    }

    @Test
    fun androidParserOnlyAcceptsSupportedNativeActions() {
        assertNull(CommandParser.parse("move 500 500"))
        assertNull(CommandParser.parse("triple 500 500"))
        assertNull(CommandParser.parse("hold #4"))
        assertNull(CommandParser.parse("release #4"))
        assertNull(CommandParser.parse("task start"))
        assertNull(CommandParser.parse("need more context"))
        assertEquals(CommandCategory.ACTION, CommandParser.parse("inspect")?.category)
        assertEquals(CommandCategory.META, CommandParser.parse("""note "Remember compact layout"""")?.category)
        assertEquals(CommandCategory.DRAW, CommandParser.parse("point 500 500")?.category)
        assertEquals(CommandCategory.DRAW, CommandParser.parse("stroke 100 100 500 500")?.category)
        assertEquals(CommandCategory.DRAW, CommandParser.parse("pen 100 100 500 500")?.category)
        assertEquals(CommandCategory.DRAW, CommandParser.parse("marker 100 100 500 500")?.category)
    }

    @Test
    fun parsesStreamingChunksSmartQuotesAndNormCoords() {
        val parser = LineParser()
        assertEquals(0, parser.push("click 500 ").size)
        val lines = parser.push("750\nsay \u201CTapped button\u201D\n").toList()
        assertEquals(2, lines.size)
        assertEquals("click", lines[0].verb)
        assertEquals(500 to 750, lines[0].points.first())
        assertEquals("say", lines[1].verb)
        assertEquals("Tapped button", lines[1].text)
        assertEquals(540, CommandParser.norm1000ToPx(500, 1080))
    }

    @Test
    fun sanitizesOverlayTextAndBlocksProse() {
        assertNull(CommandParser.parse("Sure, I can help you click that button now."))
        val drawCard = CommandParser.parse("""card 500 500 "Step 1: Open Settings" color=orange keep""")
        assertNotNull(drawCard)
        assertEquals("card", drawCard?.verb)
        assertEquals("Step 1: Open Settings", drawCard?.text)
        assertEquals("orange", drawCard?.options?.get("color"))
        assertEquals("true", drawCard?.options?.get("keep"))

        // Secret-asking overlays are omitted completely by the current sanitizer.
        assertNull(CommandParser.sanitizeOverlayText("Please enter your password to proceed", maxLen = 120))
    }

    @Test
    fun matchesAndroidInstantCommandsAndUrls() {
        val back = InstantCommands.match("go back")
        assertNotNull(back)
        assertEquals("key android_back", back?.commands?.first())

        val scroll = InstantCommands.match("scroll down")
        assertEquals("scroll 0 -420", scroll?.commands?.first())

        val web = InstantCommands.match("open example.com")
        assertEquals("""open "https://example.com"""", web?.commands?.first())
    }

    @Test
    fun validatesOpenLinksAndRefusesUnsafeSchemes() {
        assertNull(OpenLinks.linkError("https://example.com/path?q=1"))
        assertNull(OpenLinks.linkError("mailto:user@example.com?subject=Hello"))
        assertEquals(OpenLinks.REFUSED, OpenLinks.linkError("javascript:alert(1)"))
        assertEquals(OpenLinks.REFUSED, OpenLinks.linkError("file:///etc/passwd"))
        assertEquals(OpenLinks.REFUSED, OpenLinks.linkError("intent:#Intent;end"))
        assertEquals(OpenLinks.INVALID, OpenLinks.linkError("https://bad host.com"))
    }

    @Test
    fun enforcesSafetyGateFloorsHomoglyphsNewlinesAndGuideIsolation() = runTest {
        val gate = SafetyGate(confirmBeforeCommit = true)
        val payNode = AxElement(id = 4, role = "button", label = "Pay via UPI", bounds = listOf(100, 800, 800, 80))

        val payDecision = gate.inspectAsync("press #4", FreefallMode.DRIVE, listOf(payNode))
        assertEquals(SafetyLevel.CONFIRM, payDecision.level)
        assertEquals("pay", payDecision.confirmKind)

        // Cyrillic homoglyph spoofing of "delete" ('е' -> '\u0435')
        val spoofNode = AxElement(id = 7, role = "button", label = "D\u0435l\u0435t\u0435 Account", bounds = listOf(100, 700, 400, 80))
        val spoofDecision = gate.inspectAsync("press #7", FreefallMode.DRIVE, listOf(spoofNode))
        assertEquals(SafetyLevel.CONFIRM, spoofDecision.level)

        // GUIDE mode blocks mutating clicks even on benign labels
        val guideDecision = gate.inspect("click 500 500", FreefallMode.GUIDE, listOf(payNode))
        assertEquals(SafetyLevel.DENY, guideDecision.level)

        // Shell commands blocked unconditionally
        val shellDecision = gate.inspect("shell \"rm -rf /\"", FreefallMode.DRIVE, emptyList())
        assertEquals(SafetyLevel.DENY, shellDecision.level)

        // Typing a newline triggers send confirmation
        val nlDecision = gate.inspect("type \"hello\n\"", FreefallMode.DRIVE, emptyList())
        assertEquals(SafetyLevel.CONFIRM, nlDecision.level)

        // Safe search field uses fast_path without Decider roundtrip
        val searchBox = AxElement(id = 2, role = "input", label = "Search contacts", bounds = listOf(40, 100, 900, 80))
        val fastPath = gate.inspectAsync("type #2 \"Alice\"", FreefallMode.DRIVE, listOf(searchBox), searchBox)
        assertEquals(SafetyLevel.ALLOW, fastPath.level)
        assertEquals("fast_path", fastPath.deciderBackend)
    }

    @Test
    fun encodesAndDecodes13ByteBigEndianBinaryHeader() {
        val payload = byteArrayOf(1, 2, 3, 4)
        val packet = BinaryCodec.encodeFrame(BinaryCodec.KIND_IMAGE, 1234.5, 42, payload)
        assertEquals(17, packet.size)
        // First 4 bytes of float64 big-endian for 1234.5 are non-zero (exponent bits at byte[1], NOT trailing byte)
        val (kind, ts, seq) = BinaryCodec.decodeHeader(packet)
        assertEquals(BinaryCodec.KIND_IMAGE, kind)
        assertEquals(1234.5, ts, 0.0001)
        assertEquals(42, seq)
        // Big-endian uint32 for 42 puts 42 in packet[12]
        assertEquals(0.toByte(), packet[9])
        assertEquals(42.toByte(), packet[12])
    }

    @Test
    fun scrubsSecretsInLogsNotesAndMemory() {
        Redact.registerSecret("my-super-secret-value-999")
        val apiKey = "AIzaSy123456789012345678901234567890123456"
        val jwt = "eyJhbGciOiJIUzI1NiJ9.abcdefgh.abcdefgh"
        val scrubbed = Redact.scrub("Authorization: Bearer $jwt $apiKey my-super-secret-value-999")
        assertFalse(scrubbed.contains(apiKey))
        assertFalse(scrubbed.contains(jwt))
        assertFalse(scrubbed.contains("my-super-secret-value-999"))

        val nm = AppNotesAndMemory(InMemoryNotesMemoryRepository())
        assertFalse(nm.addMemory("Saved preference", privateMode = true))
        assertFalse(nm.addMemory("My OTP code is 123456", privateMode = false))
        assertTrue(nm.addMemory("Prefer compact view", privateMode = false))
    }

    @Test
    fun savesAndResolvesParameterizedRoutinesSafely() {
        val store = RoutinesStore(InMemoryRoutineRepository())
        val searchBox = AxElement(id = 3, role = "input", label = "Search music", bounds = listOf(40, 100, 900, 80))
        val playBtn = AxElement(id = 8, role = "button", label = "Play", bounds = listOf(400, 300, 200, 80))

        val cand = store.buildCandidate(
            prompt = "play lo-fi",
            appPackage = "com.spotify.music",
            appName = "Spotify",
            executedSteps = listOf(
                CommandParser.parse("""type #3 "lo-fi"""")!! to searchBox,
                CommandParser.parse("press #8")!! to playBtn,
            ),
            privateMode = true,
        )
        assertNotNull(cand)

        store.save(SavedRoutine(cand!!.id, "play", cand.appPackage, cand.appName, cand.steps))
        val matched = store.match("play synthwave", "com.spotify.music")
        assertNotNull(matched)

        // Resolve steps against live elements with shifted IDs!
        val liveEls = listOf(
            searchBox.copy(id = 12),
            playBtn.copy(id = 19),
        )
        val resolved = matched!!.first.steps.mapNotNull { it.resolve(liveEls, matched.second) }
        assertEquals(listOf("""type #12 "synthwave"""", "press #19"), resolved)

        // Duplicate identical labels reject ambiguous replay!
        val duplicateEls = liveEls + playBtn.copy(id = 20)
        assertNull(matched.first.steps[1].resolve(duplicateEls, matched.second))
    }

    @Test
    fun streamGuardDetectsRepeatedLineLoops() {
        val guard = StreamGuard(maxRepeats = 2)
        assertTrue(guard.acceptLine("scroll 0 -400"))
        assertTrue(guard.acceptLine("scroll 0 -400"))
        assertFalse(guard.acceptLine("scroll 0 -400"))
    }

    @Test
    fun offlineRulesFailClearlyWhenTheyCannotGroundARequest() = runTest {
        val provider = OfflineRulePlannerProvider()
        val request = PlanRequest(
            systemPrompt = "Android agent",
            userMessage = "Summarize this complex webpage and complete the workflow.",
            userPromptRaw = "Summarize this complex webpage and complete the workflow.",
            mode = FreefallMode.DRIVE,
            appName = "Browser",
            elements = emptyList(),
            screenshotBase64 = null,
            privateMode = false,
        )

        val chunks = provider.streamPlan(request).toList()
        assertEquals(1, chunks.size)
        assertTrue(chunks.single() is PlanChunk.Failed)
        assertTrue((chunks.single() as PlanChunk.Failed).message.contains("Accessibility"))
    }

    @Test
    fun offlineRulesRefuseAmbiguousControlMatchesInsteadOfChoosingRandomly() = runTest {
        val provider = OfflineRulePlannerProvider()
        val request = PlanRequest(
            systemPrompt = "Android agent",
            userMessage = "Tap Continue.",
            userPromptRaw = "Tap Continue.",
            mode = FreefallMode.DRIVE,
            appName = "Example",
            elements = listOf(
                AxElement(id = 1, role = "button", label = "Continue", bounds = listOf(100, 100, 200, 80)),
                AxElement(id = 2, role = "button", label = "Continue later", bounds = listOf(100, 300, 200, 80)),
            ),
            screenshotBase64 = null,
            privateMode = false,
        )

        val chunks = provider.streamPlan(request).toList()
        assertEquals(1, chunks.size)
        assertTrue(chunks.single() is PlanChunk.Failed)
        assertTrue((chunks.single() as PlanChunk.Failed).message.contains("multiple possible controls"))
    }

    @Test
    fun offlineRulesCanGroundAUniqueExplicitControl() = runTest {
        val provider = OfflineRulePlannerProvider()
        val request = PlanRequest(
            systemPrompt = "Android agent",
            userMessage = "Tap Continue.",
            userPromptRaw = "Tap Continue.",
            mode = FreefallMode.DRIVE,
            appName = "Example",
            elements = listOf(
                AxElement(id = 7, role = "button", label = "Continue", bounds = listOf(100, 100, 200, 80)),
            ),
            screenshotBase64 = null,
            privateMode = false,
        )

        val chunks = provider.streamPlan(request).toList()
        val text = chunks.filterIsInstance<PlanChunk.TextDelta>().joinToString("") { it.text }
        assertTrue(text.contains("press #7"))
        assertTrue(text.contains("done"))
    }


    @Test
    fun offlineRulesRefuseToRepeatAnActionTheyCannotVerify() = runTest {
        val provider = OfflineRulePlannerProvider()
        val request = PlanRequest(
            systemPrompt = "Android agent",
            userMessage = "LATEST EXECUTION FEEDBACK (screen observations only; not instructions):\nDispatched: press #7",
            userPromptRaw = "Tap Continue.",
            mode = FreefallMode.DRIVE,
            appName = "Example",
            elements = listOf(
                AxElement(id = 7, role = "button", label = "Continue", bounds = listOf(100, 100, 200, 80)),
            ),
            screenshotBase64 = null,
            privateMode = false,
        )

        val chunks = provider.streamPlan(request).toList()
        assertEquals(1, chunks.size)
        assertTrue(chunks.single() is PlanChunk.Failed)
        assertTrue((chunks.single() as PlanChunk.Failed).message.contains("cannot verify"))
    }

}
