package kg.qubat.ev

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

class PartnerCabinetTest {
    private val compose=createAndroidComposeRule<MainActivity>()
    private fun clearAccess() {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        c.getSharedPreferences("qubat_partner_demo_access",0).edit().clear().commit()
        c.getSharedPreferences("qubat_ui",0).edit().putString("language","ru").commit()
    }
    private val cleanup=object:TestRule {
        override fun apply(base:Statement,description:Description)=object:Statement(){override fun evaluate(){clearAccess();try{base.evaluate()}finally{clearAccess()}}}
    }
    @get:Rule val chain:RuleChain=RuleChain.outerRule(cleanup).around(compose)
    private fun scroll(tag:String):SemanticsNodeInteraction {
        compose.waitForIdle()
        // The simple report has eight header items; expanded details show twenty session rows per page.
        // Jump to its pagination instead of recursively traversing lazily prefetched semantics.
        if(tag.startsWith("network-page-")) {
            compose.onNodeWithTag("network-reports-scroll").performScrollToIndex(8+20)
            compose.waitForIdle()
            return compose.onNodeWithTag(tag).assertIsDisplayed()
        }
        val matcher=hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)
        // A press animation being idle does not imply that a pending modal action has run.
        compose.waitUntil(5000){compose.onAllNodes(matcher).fetchSemanticsNodes().size==1}
        val list=compose.onNode(matcher)
        if(tag.startsWith("network-period-")||tag=="network-station-filter")list.performScrollToIndex(0) else list.performScrollToNode(hasTestTag(tag))
        try{return compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()}catch(t:Throwable){throw AssertionError("Native partner scroll $tag failed",t)}
    }
    private fun ready(){compose.waitUntil(10000){compose.onNodeWithTag("partner-screen").stateDescriptionOnMain()=="Отчёт загружен"}}
    private fun section(name:String){compose.onNodeWithTag("network-menu").performClick();compose.onNodeWithTag("network-menu-$name").performScrollTo().performClick();compose.waitForIdle()}
    private fun preview(name:String){val dir=File(compose.activity.getExternalFilesDir(null),"partner-preview").apply{mkdirs()};File(dir,"$name.png").outputStream().use{compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}}
    @Test fun expandedNativeCabinetPersistsAndScopesEveryRole(){
        var stage="hidden entry"
        try{
            compose.waitUntil(5000){compose.onAllNodesWithTag("launch-splash").fetchSemanticsNodes().isEmpty()}
            compose.onNodeWithText("Профиль",useUnmergedTree=true).performClick()
            compose.onNodeWithTag("partner-entry").assertDoesNotExist()
            scroll("profile-about").performClick()
            compose.onNodeWithTag("partner-demo-access").performTouchInput{longClick()}
            compose.onNodeWithTag("partner-demo-demo-owner-a").performScrollTo().performClick();ready()
            stage="monitoring counts"
            scroll("network-station-count")
            compose.onNodeWithTag("network-monitor-count-points",useUnmergedTree=true).assertTextEquals("3")
            compose.onNodeWithTag("network-monitor-count-apparatus",useUnmergedTree=true).assertTextEquals("3")
            compose.onNodeWithTag("network-monitor-count-ports",useUnmergedTree=true).assertTextEquals("6")
            scroll("network-monitor-point-partner-demo-a-1").performClick()
            compose.waitUntil(5000){compose.onAllNodes(hasTestTag("network-monitor-count-points") and hasText("1"),useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            scroll("network-station-count")
            compose.onNodeWithTag("network-monitor-count-points",useUnmergedTree=true).assertTextEquals("1")
            compose.onNodeWithTag("network-monitor-count-apparatus",useUnmergedTree=true).assertTextEquals("1")
            compose.onNodeWithTag("network-monitor-count-ports",useUnmergedTree=true).assertTextEquals("2")
            scroll("network-monitor-apparatus-partner-demo-a-1-1").assertIsDisplayed()
            scroll("network-monitor-selector").performClick()
            compose.onNodeWithTag("network-monitor-select-all").performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-monitor-select-all").fetchSemanticsNodes().isEmpty() && compose.onAllNodes(hasTestTag("network-monitor-count-points") and hasText("3"),useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            scroll("network-station-count")
            compose.onNodeWithTag("network-monitor-count-points",useUnmergedTree=true).assertTextEquals("3")
            stage="native point tariff"
            section("points")
            scroll("network-point-partner-demo-a-1").performClick()
            scroll("network-point-tab-parameters").performClick()
            scroll("network-tariff-edit").performClick()
            compose.onNodeWithTag("network-tariff-customer").performScrollTo().performTextReplacement("14.75")
            val tomorrow=LocalDate.now(PARTNER_ZONE).plusDays(1).toString()
            compose.onNodeWithTag("network-tariff-from").performScrollTo().performClick()
            assertNativeCalendar("ru")
            saveNativeCalendarPreview("calendar-tariff")
            confirmCalendarDate(LocalDate.parse(tomorrow))
            compose.onNodeWithTag("network-tariff-reason").performScrollTo().performTextReplacement("ДЕМО тест новой версии")
            compose.onNodeWithTag("network-tariff-editor-save").performClick()
            compose.onNodeWithTag("network-tariff-editor").assertDoesNotExist()
            stage="report filters and pagination"
            section("reports")
            scroll("network-period-custom").performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-date-from").fetchSemanticsNodes().isNotEmpty()}
            val calendarToday=LocalDate.now(PARTNER_ZONE)
            compose.onNodeWithTag("network-date-from").performClick()
            assertNativeCalendar("ru")
            saveNativeCalendarPreview("calendar-period")
            confirmCalendarDate(calendarToday.plusDays(1))
            compose.onNodeWithTag("network-date-apply").assertIsNotEnabled()
            compose.onNodeWithTag("network-date-from").performClick()
            confirmCalendarDate(calendarToday.minusDays(6))
            compose.onNodeWithTag("network-date-to").performClick()
            confirmCalendarDate(calendarToday)
            compose.onNodeWithTag("network-date-apply").assertIsEnabled().performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-date-from").fetchSemanticsNodes().isEmpty()}
            scroll("network-period-week").performClick()
            scroll("network-station-filter").performClick()
            compose.onNodeWithTag("network-select-station-partner-demo-b-1").assertDoesNotExist()
            compose.onNodeWithTag("network-select-station-").performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-select-station-").fetchSemanticsNodes().isEmpty()}
            compose.waitForIdle()
            scroll("network-report-summary")
            compose.onNodeWithTag("network-search").assertDoesNotExist()
            compose.onNodeWithTag("network-reports-scroll").performScrollToKey("details")
            compose.onNodeWithTag("network-report-details").assertIsDisplayed().performClick()
            compose.waitUntil(5000){compose.onAllNodesWithText("Скрыть зарядки").fetchSemanticsNodes().isNotEmpty()}
            scroll("network-page-next").assertIsEnabled().performClick()
            compose.waitUntil(5000){compose.onAllNodes(hasTestTag("network-page-label") and hasText("2 / 4")).fetchSemanticsNodes().isNotEmpty()}
            scroll("network-page-label")
            compose.onNodeWithTag("network-page-label").assertTextEquals("2 / 4")
            scroll("network-report-summary");preview("android-expanded-reports")
            val state=NativePartnerDisk(compose.activity).load()
            val repo=NativePartnerRepository(NativePartnerRepository.accounts.first{it.id=="demo-owner-a"},state)
            val report=repo.report(NativeReportFilter(PartnerPeriod.sevenDays(state.today)))
            File(compose.activity.getExternalFilesDir(null),"partner-preview/${NativePartnerExcel.fileName(report)}").outputStream().use{NativePartnerExcel.write(report,it)}
            stage="monthly invoice"
            section("finance")
            scroll("network-period-previous").performClick()
            val previous=YearMonth.now(PARTNER_ZONE).minusMonths(1)
            val previousCaption=previous.format(java.time.format.DateTimeFormatter.ofPattern("MM.yyyy"))
            compose.waitUntil(5000){compose.onAllNodes(hasTestTag("network-period-label") and hasText(previousCaption,substring=true),useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            scroll("network-finance-bills").performClick()
            compose.waitUntil(5000){compose.onNodeWithTag("network-finance-bills").stateDescriptionOnMain()=="Развёрнуто"}
            scroll("network-bill-edit-$previous").performClick()
            compose.onNodeWithTag("network-bill-amount").performScrollTo().performTextReplacement("6543.21")
            compose.onNodeWithTag("network-bill-number").performScrollTo().performTextReplacement("DEMO-NATIVE-001")
            compose.onNodeWithTag("network-bill-reason").performScrollTo().performTextReplacement("Проверка квитанции Android")
            compose.onNodeWithTag("network-bill-save").performClick()
            compose.onNodeWithTag("network-bill-save").assertDoesNotExist()
            check(state.monthBills.any{it.billNumber=="DEMO-NATIVE-001" && it.electricityKgs.toPlainString()=="6543.21"})
            compose.activityRule.scenario.recreate();ready()
            scroll("network-finance-profit");preview("android-expanded-finance")
            stage="brands and access"
            section("brands");scroll("network-brand-create").assertIsEnabled()
            section("access");scroll("network-access-invite").assertIsEnabled()
            scroll("network-member-open-demo-employee")
            compose.onNodeWithTag("network-member-revoke-demo-employee").assertDoesNotExist()
            compose.onNodeWithTag("network-member-open-demo-employee").performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-member-edit-demo-employee").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithTag("network-member-revoke-demo-employee").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Закрыть").performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-member-edit-demo-employee").fetchSemanticsNodes().isEmpty()}
            stage="observer cannot change prices"
            section("profile")
            scroll("network-profile-count-points")
            compose.onNodeWithTag("network-profile-count-points",useUnmergedTree=true).assertTextEquals("3")
            compose.onNodeWithTag("network-profile-count-apparatus",useUnmergedTree=true).assertTextEquals("3")
            compose.onNodeWithTag("network-profile-count-ports",useUnmergedTree=true).assertTextEquals("6")
            scroll("network-profile-go-finance").assertIsDisplayed()
            scroll("partner-switch-demo").performClick()
            compose.onNodeWithTag("partner-demo-demo-observer").performScrollTo().performClick();ready()
            section("points");scroll("network-point-partner-demo-a-1").performClick()
            scroll("network-point-tab-parameters").performClick()
            compose.onNodeWithTag("network-tariff-edit").assertDoesNotExist()
            stage="owner B scope and unknown payments"
            section("profile");scroll("partner-switch-demo").performClick()
            compose.onNodeWithTag("partner-demo-demo-owner-b").performScrollTo().performClick();ready()
            section("reports");scroll("network-station-filter").performClick()
            compose.onNodeWithTag("network-select-station-partner-demo-a-1").assertDoesNotExist()
            compose.onNodeWithTag("network-select-station-").performClick()
            compose.waitUntil(5000){compose.onAllNodesWithTag("network-select-station-").fetchSemanticsNodes().isEmpty()}
            compose.waitForIdle()
            stage="back and sign out"
            compose.onNodeWithTag("partner-back").performClick()
            scroll("partner-entry").performClick();ready()
            section("profile");scroll("partner-sign-out").performClick()
            compose.onNodeWithTag("partner-screen").assertDoesNotExist()
            compose.onNodeWithTag("partner-entry").assertDoesNotExist()
            stage="on-disk snapshot round trip"
            val restored=NativeStateCodec.decode(File(compose.activity.filesDir,"qubat-partner-network-v2.bin").readBytes())
            check(restored.tariffs.any{it.stationId=="partner-demo-a-1" && it.customerRate.compareTo(java.math.BigDecimal("14.75"))==0})
        }catch(failure:Throwable){throw AssertionError("Native partner stage $stage: ${failure.message}",failure)}
    }
}
