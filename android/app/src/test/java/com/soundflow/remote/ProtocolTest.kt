package com.soundflow.remote

import com.soundflow.remote.model.ChannelMeter
import com.soundflow.remote.model.DeckButton
import com.soundflow.remote.model.DeckMacroStep
import com.soundflow.remote.model.DspNodeConfig
import com.soundflow.remote.model.DspParams
import com.soundflow.remote.model.EqBand
import com.soundflow.remote.model.EqFilterType
import com.soundflow.remote.model.InputSource
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.model.PairingUriParser
import com.soundflow.remote.model.SaturatorType
import com.soundflow.remote.model.SfxClip
import com.soundflow.remote.network.AndroidUpdateManifest
import com.soundflow.remote.network.AppUpdater
import com.soundflow.remote.network.AuthCrypto
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class ProtocolTest {
    @Test
    fun parsesValidSoundFlowPairingUri() {
        val parsed = PairingUriParser.parse("soundflow://192.168.1.45:9753?token=AB12CD34&name=GamingPC")
        assertNotNull(parsed)
        assertEquals("192.168.1.45", parsed!!.ip)
        assertEquals(9753, parsed.port)
        assertEquals("AB12CD34", parsed.token)
        assertEquals("GamingPC", parsed.name)
    }

    @Test
    fun rejectsInvalidPairingUri() {
        assertNull(PairingUriParser.parse("https://example.com"))
        assertNull(PairingUriParser.parse("soundflow://192.168.1.45:9753"))
    }

    @Test
    fun deserializesMixerConfigFromRustPayload() {
        val sample = """
            {
              "inputs": [
                {
                  "id": "in-1",
                  "name": "MIC",
                  "volume_db": -3.5,
                  "muted": false,
                  "solo": false,
                  "fx_enabled": true,
                  "hw_routes": ["hw-1"],
                  "bus_routes": ["bus-1"],
                  "dsp_chain": [{"id": "n1", "kind": "Gate", "bypassed": false}],
                  "active_persona": "mic-gaming"
                }
              ],
              "hw_outputs": [
                {"id": "hw-1", "name": "FONES", "volume_db": 0.0, "muted": false}
              ],
              "buses": [
                {"id": "bus-1", "name": "BUS 1", "volume_db": 0.0, "muted": false}
              ],
              "personas": [
                {"id": "mic-gaming", "name": "Gaming Clean", "category": "Voice"}
              ]
            }
        """.trimIndent()
        val json = Json { ignoreUnknownKeys = true }
        val cfg = json.decodeFromString<MixerConfig>(sample)
        assertEquals(1, cfg.inputs.size)
        assertEquals("MIC", cfg.inputs[0].name)
        assertEquals(1, cfg.hwOutputs.size)
        assertEquals(1, cfg.buses.size)
    }

    @Test
    fun deckButtonBackwardCompatibleAndSupportsMacroSteps() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """
            {"id":"b1","label":"Mute MIC","colorKey":"danger","iconKey":"mic","actionType":"TOGGLE_INPUT_MUTE","targetId":"in-1"}
        """.trimIndent()
        val legacy = json.decodeFromString<DeckButton>(legacyJson)
        assertTrue(legacy.macroSteps.isEmpty())

        val macroBtn = DeckButton(
            id = "m1",
            label = "Live Mode",
            actionType = "MACRO",
            macroSteps = listOf(
                DeckMacroStep(actionType = "SET_INPUT_MUTE", targetId = "in-1", valueDb = 0f),
                DeckMacroStep(actionType = "SET_INPUT_FX", targetId = "in-1", valueDb = 1f),
                DeckMacroStep(actionType = "ADJUST_INPUT_VOLUME", targetId = "in-1", valueDb = 3f),
            ),
        )
        val encoded = json.encodeToString(macroBtn)
        val decoded = json.decodeFromString<DeckButton>(encoded)
        assertEquals(3, decoded.macroSteps.size)
        assertEquals(3f, decoded.macroSteps[2].valueDb)
    }

    @Test
    fun deserializesAndroidUpdateManifestWithAndWithoutOptionalFields() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }

        val fullJson = """
            {
              "versionCode": 6,
              "versionName": "0.4.0",
              "notes": "Melhorias de estabilidade",
              "url": "http://192.168.15.10:8080/soundflow/app-0.4.0.apk",
              "sha256": "ABCDEF1234567890",
              "extraField": true
            }
        """.trimIndent()
        val full = json.decodeFromString<AndroidUpdateManifest>(fullJson)
        assertEquals(6, full.versionCode)
        assertEquals("0.4.0", full.versionName)
        assertEquals("Melhorias de estabilidade", full.notes)
        assertEquals("http://192.168.15.10:8080/soundflow/app-0.4.0.apk", full.url)
        assertEquals("ABCDEF1234567890", full.sha256)

        val minimalJson = """
            {
              "versionCode": 7,
              "versionName": "0.5.0",
              "url": "https://home.local/soundflow-latest.apk"
            }
        """.trimIndent()
        val minimal = json.decodeFromString<AndroidUpdateManifest>(minimalJson)
        assertEquals(7, minimal.versionCode)
        assertEquals("0.5.0", minimal.versionName)
        assertEquals("", minimal.notes)
        assertEquals("https://home.local/soundflow-latest.apk", minimal.url)
        assertNull(minimal.sha256)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun deserializesAndEncodesAllNineDspParamsAndChannelMeter() {
        val codec = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
            explicitNulls = true
        }

        val allEqBands = EqFilterType.entries.mapIndexed { idx, ft ->
            EqBand(
                enabled = idx % 2 == 0,
                freqHz = 80f + idx * 500f,
                gainDb = if (idx == 0) 0f else (idx - 3) * 1.5f,
                q = 0.71f + idx * 0.2f,
                filterType = ft,
                color = if (idx == 0) "#3B82F6" else null,
            )
        }

        val samples: List<Pair<String, DspParams>> = listOf(
            "Gain" to DspParams.Gain(gainDb = -2.5f, pan = 0.3f, mono = true),
            "NoiseSuppression" to DspParams.NoiseSuppression(strength = 0.9f, mix = 0.8f),
            "Gate" to DspParams.Gate(
                thresholdDb = -40f,
                attackMs = 6f,
                holdMs = 200f,
                releaseMs = 180f,
                rangeDb = -70f,
                hysteresisDb = 3f,
                downwardExpander = true,
                sidechainHpHz = 90f,
                sidechainLpHz = 12000f,
                sidechainSourceId = null,
            ),
            "Compressor" to DspParams.Compressor(
                thresholdDb = -18f,
                ratio = 4.0f,
                attackMs = 8f,
                releaseMs = 110f,
                kneeDb = 5f,
                makeupDb = 2.5f,
                autoMakeup = true,
                sidechainHpHz = 60f,
                sidechainLpHz = 18000f,
                sidechainSourceId = "in-1",
            ),
            "Limiter" to DspParams.Limiter(ceilingDb = -0.5f, releaseMs = 45f),
            "DeEsser" to DspParams.DeEsser(freqHz = 6800f, thresholdDb = -22f, rangeDb = -10f),
            "Eq" to DspParams.Eq(hpfEnabled = true, hpfHz = 95f, bands = allEqBands),
            "Saturator" to DspParams.Saturator(
                driveDb = 6.5f,
                warmth = 0.5f,
                toneHz = 14000f,
                mix = 0.7f,
                outputDb = -1.5f,
                satType = SaturatorType.Tape,
                bias = 0.1f,
                oversampling = true,
            ),
            "Reverb" to DspParams.Reverb(
                roomSize = 0.6f,
                damping = 0.35f,
                preDelayMs = 20f,
                width = 0.9f,
                lowCutHz = 150f,
                mix = 0.3f,
            ),
        )

        val expectedKeys = mapOf(
            "Gain" to setOf("type", "gain_db", "pan", "mono"),
            "NoiseSuppression" to setOf("type", "strength", "mix"),
            "Gate" to setOf(
                "type", "threshold_db", "attack_ms", "hold_ms", "release_ms",
                "range_db", "hysteresis_db", "downward_expander",
                "sidechain_hp_hz", "sidechain_lp_hz", "sidechain_source_id",
            ),
            "Compressor" to setOf(
                "type", "threshold_db", "ratio", "attack_ms", "release_ms",
                "knee_db", "makeup_db", "auto_makeup",
                "sidechain_hp_hz", "sidechain_lp_hz", "sidechain_source_id",
            ),
            "Limiter" to setOf("type", "ceiling_db", "release_ms"),
            "DeEsser" to setOf("type", "freq_hz", "threshold_db", "range_db"),
            "Eq" to setOf("type", "hpf_enabled", "hpf_hz", "bands"),
            "Saturator" to setOf(
                "type", "drive_db", "warmth", "tone_hz", "mix",
                "output_db", "sat_type", "bias", "oversampling",
            ),
            "Reverb" to setOf(
                "type", "room_size", "damping", "pre_delay_ms",
                "width", "low_cut_hz", "mix",
            ),
        )

        for ((typeName, params) in samples) {
            val encoded = codec.encodeToString(DspParams.serializer(), params)
            val obj: JsonObject = codec.parseToJsonElement(encoded).jsonObject
            assertEquals(typeName, obj["type"]?.jsonPrimitive?.content)
            assertEquals(expectedKeys[typeName], obj.keys)

            val decoded = codec.decodeFromString(DspParams.serializer(), encoded)
            assertEquals(params, decoded)
        }

        // Verify all 8 EqFilterType values roundtrip in Eq JSON
        val eqJson = codec.encodeToString(
            DspParams.serializer(),
            DspParams.Eq(hpfEnabled = true, hpfHz = 95f, bands = allEqBands),
        )
        val eqObj = codec.parseToJsonElement(eqJson).jsonObject
        val bandTypes = eqObj["bands"]!!.jsonArray.map {
            it.jsonObject["filter_type"]!!.jsonPrimitive.content
        }
        assertEquals(EqFilterType.entries.map { it.name }, bandTypes)

        // Verify all 4 SaturatorType values roundtrip
        for (satType in SaturatorType.entries) {
            val sat = DspParams.Saturator(satType = satType)
            val satEncoded = codec.encodeToString(DspParams.serializer(), sat)
            val satObj = codec.parseToJsonElement(satEncoded).jsonObject
            assertEquals(satType.name, satObj["sat_type"]?.jsonPrimitive?.content)
            assertEquals(sat, codec.decodeFromString(DspParams.serializer(), satEncoded))
        }

        // Verify expanded ChannelMeter decoding
        val meterJson = """
            {
              "peak_l_db": -6.5,
              "peak_r_db": -7.0,
              "dsp_gr_db": {"n-comp": -4.2, "n-gate": -12.0},
              "gate_open": false,
              "pre_spectrum": [-40.0, -32.5, -20.0],
              "post_spectrum": [-38.0, -30.0, -18.5],
              "lufs_momentary": -16.4
            }
        """.trimIndent()
        val meter = codec.decodeFromString<ChannelMeter>(meterJson)
        assertEquals(-6.5f, meter.peakLDb, 1e-4f)
        assertEquals(-7.0f, meter.peakRDb, 1e-4f)
        assertEquals(-4.2f, meter.dspGrDb["n-comp"] ?: 0f, 1e-4f)
        assertEquals(-12.0f, meter.dspGrDb["n-gate"] ?: 0f, 1e-4f)
        assertEquals(false, meter.gateOpen)
        assertEquals(listOf(-40.0f, -32.5f, -20.0f), meter.preSpectrum)
        assertEquals(listOf(-38.0f, -30.0f, -18.5f), meter.postSpectrum)
        assertEquals(-16.4f, meter.lufsMomentary, 1e-4f)

        // Verify backward compatibility when DspNodeConfig omits params
        val legacyNodeJson = """{"id":"n-legacy","kind":"Compressor","bypassed":true}"""
        val legacyNode = codec.decodeFromString<DspNodeConfig>(legacyNodeJson)
        assertNull(legacyNode.params)
        assertTrue(legacyNode.bypassed)
        assertTrue(legacyNode.resolvedParams() is DspParams.Compressor)
    }

    @Test
    fun securityHardeningHelpersValidateAuthProofUpdateUrlsAndSha256() {
        // HMAC-SHA256 proof matches direct javax.crypto.Mac over uppercased trimmed token
        val nonceVector = "what do ya want for nothing?"
        val expectedMac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec("JEFE".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        }.doFinal(nonceVector.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.US, it) }

        val proofJefe = AuthCrypto.computeProof("Jefe", nonceVector)
        assertEquals(64, proofJefe.length)
        assertTrue(proofJefe.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(expectedMac, proofJefe)

        // Token normalization (trim + uppercase) and nonce sensitivity
        val p1 = AuthCrypto.computeProof("ab12cd34", "nonce123")
        val p2 = AuthCrypto.computeProof("  AB12CD34  ", "nonce123")
        val p3 = AuthCrypto.computeProof("ab12cd34", "nonce456")
        assertEquals(p1, p2)
        assertNotEquals(p1, p3)
        assertEquals(64, p1.length)
        assertTrue(p1.all { it in '0'..'9' || it in 'a'..'f' })

        // Allowed update URLs
        val allowedUrls = listOf(
            "https://example.com/app.apk",
            "http://192.168.15.10:8080/app.apk",
            "http://10.0.0.5/manifest.json",
            "http://172.16.0.2/a.apk",
            "http://home.local/a.apk",
            "http://localhost:8080/a.apk",
            "http://127.0.0.1/a.apk",
            "http://[::1]:8080/a.apk",
        )
        for (url in allowedUrls) {
            assertTrue("Expected allowed URL: $url", AppUpdater.isAllowedUpdateUrl(url))
        }

        // Rejected update URLs
        val rejectedUrls = listOf(
            "http://example.com/app.apk",
            "http://172.32.0.1/app.apk",
            "http://192.168.999.1/a.apk",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "",
            "   ",
            "https://example.com/app.apk\n",
            "https://example.com/app\n.apk",
            "https://example.com/app file.apk",
        )
        for (url in rejectedUrls) {
            assertFalse("Expected rejected URL: $url", AppUpdater.isAllowedUpdateUrl(url))
        }

        // SHA-256 hex validation
        val lowerHex = "0123456789abcdef".repeat(4)
        val upperHex = lowerHex.uppercase(Locale.US)
        assertTrue(AppUpdater.isValidSha256Hex(lowerHex))
        assertTrue(AppUpdater.isValidSha256Hex(upperHex))
        assertFalse(AppUpdater.isValidSha256Hex(null))
        assertFalse(AppUpdater.isValidSha256Hex(""))
        assertFalse(AppUpdater.isValidSha256Hex("   "))
        assertFalse(AppUpdater.isValidSha256Hex(lowerHex.dropLast(1)))
        assertFalse(AppUpdater.isValidSha256Hex(lowerHex.dropLast(1) + "g"))
    }

    @Test
    fun monotonicLyricsPositionIgnoresWallClockAndAppliesOffsetAndCap() {
        val pos = com.soundflow.remote.ui.computeMonotonicLyricsPositionMs(
            basePositionMs = 30_000L,
            durationMs = 180_000L,
            isPlaying = true,
            receivedAtElapsedMs = 5_000L,
            nowElapsedMs = 6_450L,
            offsetMs = 200,
        )
        assertEquals(31_650L, pos)

        val negativeOffsetClamped = com.soundflow.remote.ui.computeMonotonicLyricsPositionMs(
            basePositionMs = 100L,
            durationMs = 180_000L,
            isPlaying = false,
            receivedAtElapsedMs = 5_000L,
            nowElapsedMs = 9_000L,
            offsetMs = -500,
        )
        assertEquals(0L, negativeOffsetClamped)

        val cappedAtDuration = com.soundflow.remote.ui.computeMonotonicLyricsPositionMs(
            basePositionMs = 179_000L,
            durationMs = 180_000L,
            isPlaying = true,
            receivedAtElapsedMs = 1_000L,
            nowElapsedMs = 5_000L,
            offsetMs = 400,
        )
        assertEquals(180_000L, cappedAtDuration)
    }

    @Test
    fun deserializesSfxClipsSoundboardInputSourceAndBackwardCompat() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }

        val fullClipJson = """
            {"id":"sfx-12345678","name":"Airhorn","file_path":"C:/sfx/airhorn.wav","volume_db":-2.5,"color_key":"amber","duration_ms":1450}
        """.trimIndent()
        val fullClip = json.decodeFromString<SfxClip>(fullClipJson)
        assertEquals("sfx-12345678", fullClip.id)
        assertEquals("Airhorn", fullClip.name)
        assertEquals("C:/sfx/airhorn.wav", fullClip.filePath)
        assertEquals(-2.5f, fullClip.volumeDb, 1e-4f)
        assertEquals("amber", fullClip.colorKey)
        assertEquals(1450L, fullClip.durationMs)

        val minimalClipJson = """{"id":"sfx-min","name":"Beep"}"""
        val minimalClip = json.decodeFromString<SfxClip>(minimalClipJson)
        assertEquals("sfx-min", minimalClip.id)
        assertEquals("Beep", minimalClip.name)
        assertEquals("", minimalClip.filePath)
        assertEquals(0f, minimalClip.volumeDb, 1e-4f)
        assertNull(minimalClip.colorKey)
        assertEquals(0L, minimalClip.durationMs)

        val cfgWithSfxJson = """
            {
              "inputs": [
                {
                  "id": "in-sfx",
                  "name": "SFX",
                  "source": {"kind": "Soundboard"},
                  "volume_db": 0.0,
                  "muted": false,
                  "solo": false,
                  "fx_enabled": false
                }
              ],
              "sfx_clips": [
                {"id":"sfx-12345678","name":"Airhorn","file_path":"airhorn.wav","volume_db":0.0,"color_key":"amber","duration_ms":1450}
              ]
            }
        """.trimIndent()
        val cfgWithSfx = json.decodeFromString<MixerConfig>(cfgWithSfxJson)
        assertEquals(1, cfgWithSfx.inputs.size)
        assertEquals("Soundboard", cfgWithSfx.inputs[0].source.kind)
        assertEquals("Soundboard (SFX)", cfgWithSfx.inputs[0].source.displayLabel())
        assertEquals("Soundboard (SFX)", InputSource(kind = "Soundboard").displayLabel())
        assertEquals(1, cfgWithSfx.sfxClips.size)
        assertEquals("sfx-12345678", cfgWithSfx.sfxClips[0].id)

        // Backward compatibility when sfx_clips and source are omitted
        val legacyCfgJson = """
            {
              "inputs": [
                {"id":"in-1","name":"MIC","volume_db":0.0,"muted":false,"solo":false,"fx_enabled":true}
              ]
            }
        """.trimIndent()
        val legacyCfg = json.decodeFromString<MixerConfig>(legacyCfgJson)
        assertTrue(legacyCfg.sfxClips.isEmpty())
        assertEquals("None", legacyCfg.inputs[0].source.kind)
        assertEquals("Sem fonte", legacyCfg.inputs[0].source.displayLabel())
    }

    @Test
    fun deckButtonRoundTripsPlaySfxAndStopAllSfxDirectAndInMacro() {
        val json = Json { ignoreUnknownKeys = true }

        val playBtn = DeckButton(
            id = "sfx-btn-1",
            label = "Airhorn",
            colorKey = "amber",
            iconKey = "soundboard",
            actionType = "PLAY_SFX",
            targetId = "sfx-12345678",
        )
        val playDecoded = json.decodeFromString<DeckButton>(json.encodeToString(playBtn))
        assertEquals("PLAY_SFX", playDecoded.actionType)
        assertEquals("sfx-12345678", playDecoded.targetId)
        assertEquals("soundboard", playDecoded.iconKey)

        val stopBtn = DeckButton(
            id = "sfx-stop-1",
            label = "Parar SFX",
            colorKey = "danger",
            iconKey = "soundboard",
            actionType = "STOP_ALL_SFX",
        )
        val stopDecoded = json.decodeFromString<DeckButton>(json.encodeToString(stopBtn))
        assertEquals("STOP_ALL_SFX", stopDecoded.actionType)

        val macroBtn = DeckButton(
            id = "sfx-macro-1",
            label = "Horn + Stop",
            actionType = "MACRO",
            macroSteps = listOf(
                DeckMacroStep(actionType = "STOP_ALL_SFX"),
                DeckMacroStep(actionType = "PLAY_SFX", targetId = "sfx-12345678"),
            ),
        )
        val macroDecoded = json.decodeFromString<DeckButton>(json.encodeToString(macroBtn))
        assertEquals(2, macroDecoded.macroSteps.size)
        assertEquals("STOP_ALL_SFX", macroDecoded.macroSteps[0].actionType)
        assertEquals("PLAY_SFX", macroDecoded.macroSteps[1].actionType)
        assertEquals("sfx-12345678", macroDecoded.macroSteps[1].targetId)
    }
}
