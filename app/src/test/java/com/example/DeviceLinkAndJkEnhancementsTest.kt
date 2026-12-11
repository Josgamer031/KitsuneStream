package com.example

import com.example.data.JkAnimeLegacyParser
import com.example.data.JkAnimeRepository
import com.example.model.DeviceLinkCodeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceLinkAndJkEnhancementsTest {

    @Test
    fun testDeviceLinkCodeHelper_generationAndValidation() {
        val code = DeviceLinkCodeHelper.generateCode()
        assertEquals(8, code.length)
        assertTrue(DeviceLinkCodeHelper.isValidCode(code))

        val formatted = DeviceLinkCodeHelper.formatCode(code)
        assertEquals(9, formatted.length)
        assertEquals('-', formatted[4])
        assertTrue(DeviceLinkCodeHelper.isValidCode(formatted))

        val normalized = DeviceLinkCodeHelper.normalizeCode("ab12-cd34")
        assertEquals("AB12CD34", normalized)
        assertTrue(DeviceLinkCodeHelper.isValidCode("ab12-cd34"))

        assertFalse(DeviceLinkCodeHelper.isValidCode("123"))
        assertFalse(DeviceLinkCodeHelper.isValidCode("TOO-LONG-CODE-12345"))
        assertFalse(DeviceLinkCodeHelper.isValidCode("ABCD@123"))
    }

    @Test
    fun testJkAnimeLegacyParser_normalizeJkStatus() {
        assertEquals("Finalizado", JkAnimeLegacyParser.normalizeJkStatus("Finalizado"))
        assertEquals("Finalizado", JkAnimeLegacyParser.normalizeJkStatus("finalizada"))
        assertEquals("Finalizado", JkAnimeLegacyParser.normalizeJkStatus("Concluido"))
        assertEquals("En emisión", JkAnimeLegacyParser.normalizeJkStatus("En emision"))
        assertEquals("En emisión", JkAnimeLegacyParser.normalizeJkStatus("En emisión"))
        assertEquals("Próximamente", JkAnimeLegacyParser.normalizeJkStatus("Próximamente"))
    }

    @Test
    fun testJkAnimeLegacyParser_parseDirectoryOrSearch_completedMarathonItems() {
        val sampleDirectoryHtml = """
            <html><body>
              <div class="anime__item">
                <div class="anime__item__pic" data-setbg="https://cdn.jkanime.net/frieren.jpg">
                  <div class="ep">Finalizado</div>
                </div>
                <div class="anime__item__text">
                  <ul><li>Anime</li></ul>
                  <h5><a href="https://jkanime.net/sousou-no-frieren/">Sousou no Frieren</a></h5>
                  <p class="synopsis">Historia de la elfa maga Frieren.</p>
                </div>
              </div>
              <div class="anime__item">
                <div class="anime__item__pic" style="background-image: url('https://cdn.jkanime.net/bleach.jpg')">
                  <div class="ep">Finalizado</div>
                </div>
                <div class="anime__item__text">
                  <h5><a href="https://jkanime.net/bleach/">Bleach</a></h5>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val directoryPage = JkAnimeLegacyParser.parseDirectoryOrSearch(sampleDirectoryHtml, 1)
        val results = directoryPage.items
        assertEquals(2, results.size)
        assertEquals("sousou-no-frieren", results[0].slug)
        assertEquals("Sousou no Frieren", results[0].title)
        assertEquals("Finalizado", results[0].status)
        assertEquals("https://cdn.jkanime.net/frieren.jpg", results[0].coverUrl)

        assertEquals("bleach", results[1].slug)
        assertEquals("Finalizado", results[1].status)
        assertEquals("https://cdn.jkanime.net/bleach.jpg", results[1].coverUrl)
    }

    @Test
    fun testAniListCharactersParser_extractsValidCharacters() {
        val sampleJson = """
            {
              "data": {
                "Media": {
                  "characters": {
                    "edges": [
                      {
                        "role": "MAIN",
                        "node": {
                          "id": 182245,
                          "name": {
                            "full": "Frieren",
                            "native": "フリーレン"
                          },
                          "image": {
                            "large": "https://s4.anilist.co/file/anilistcdn/character/large/b182245.jpg"
                          },
                          "description": "An elven mage who was a former member of the Hero Party."
                        },
                        "voiceActors": [
                          {
                            "id": 95185,
                            "languageV2": "Japanese",
                            "name": {
                              "full": "Atsumi Tanezaki",
                              "native": "種﨑敦美"
                            },
                            "image": {
                              "medium": "https://s4.anilist.co/file/anilistcdn/staff/medium/n95185.jpg"
                            }
                          }
                        ]
                      },
                      {
                        "role": "SUPPORTING",
                        "node": {
                          "id": 182246,
                          "name": {
                            "full": "Fern",
                            "native": "フェルン"
                          },
                          "image": {
                            "large": "https://s4.anilist.co/file/anilistcdn/character/large/b182246.jpg"
                          },
                          "description": "A human mage apprenticed to Frieren."
                        },
                        "voiceActors": [
                          {
                            "id": 12345,
                            "languageV2": "Japanese",
                            "name": {
                              "full": "Kana Ichinose",
                              "native": "市ノ瀬加那"
                            },
                            "image": {
                              "medium": "https://s4.anilist.co/file/anilistcdn/staff/medium/n12345.jpg"
                            }
                          }
                        ]
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = JkAnimeRepository.parseAniListCharacters(sampleJson)
        assertEquals(2, parsed.size)

        val frieren = parsed[0]
        assertEquals("182245", frieren.id)
        assertEquals("Frieren", frieren.name)
        assertEquals("フリーレン", frieren.nativeName)
        assertEquals("Principal", frieren.role)
        assertEquals("https://s4.anilist.co/file/anilistcdn/character/large/b182245.jpg", frieren.imageUrl)
        assertEquals("Atsumi Tanezaki", frieren.voiceActorName)
        assertEquals("https://s4.anilist.co/file/anilistcdn/staff/medium/n95185.jpg", frieren.voiceActorImageUrl)

        val fern = parsed[1]
        assertEquals("182246", fern.id)
        assertEquals("Fern", fern.name)
        assertEquals("Secundario", fern.role)
        assertEquals("Kana Ichinose", fern.voiceActorName)
    }
}
