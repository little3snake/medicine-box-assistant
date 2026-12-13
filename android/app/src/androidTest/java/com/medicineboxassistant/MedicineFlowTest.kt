package com.medicineboxassistant

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

class MedicineFlowTest {
    @get:Rule(order = 0) val cleanPreferences = object : ExternalResource() {
        override fun before() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.getSharedPreferences("medicine-box", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private fun findDemo(confirmationAction: String) {
        compose.onNodeWithContentDescription("Название лекарства").performTextInput("Учебная упаковка")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Найти лекарство", substring = false))
        compose.onNodeWithText("Найти лекарство").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5000) { compose.onAllNodesWithText(confirmationAction).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Отправить вопрос").assertDoesNotExist()
    }

    @Test fun confirmationGatesChatAndDemoNeverPretendsToBeMedicalAnswer() {
        compose.onNodeWithText("Чат").performClick()
        compose.onNodeWithText("Найти лекарство", substring = false).performClick()
        findDemo(confirmationAction = "Всё совпадает, продолжить")
        compose.onNodeWithText("Всё совпадает, продолжить").performScrollTo().performClick()
        compose.onNodeWithText("Для чего применяется?").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Недостаточно сведений в инструкции").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Это учебный пример интерфейса. Медицинские ответы доступны в режиме API по настоящей инструкции.").assertExists()
    }

    @Test fun cabinetSurvivesActivityRecreationAndOpensDetails() {
        compose.onNodeWithText("Аптечка").performClick()
        compose.onNodeWithText("Добавить лекарство").performClick()
        compose.onNodeWithText("Найти по названию").performScrollTo().performClick()
        findDemo(confirmationAction = "Сохранить в аптечку")
        compose.onNodeWithText("Всё совпадает, продолжить").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Сохранить в аптечку"))
        compose.onNodeWithText("Сохранить в аптечку").performClick()
        compose.onNodeWithText("Сохранить", substring = false).performClick()
        compose.onNodeWithText("Моя аптечка").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Аптечка").performClick()
        compose.onNodeWithText("Срок не указан", substring = true).assertExists()
        compose.onNodeWithText("Подробнее").performClick()
        compose.onNodeWithText("Изменить срок").assertExists()
        compose.onNodeWithText("Отправить вопрос").assertDoesNotExist()
    }

    @Test fun searchConfirmationDoesNotOpenChat() {
        compose.onNodeWithText("Найти по названию").performScrollTo().performClick()
        findDemo(confirmationAction = "Сохранить в аптечку")
        compose.onNodeWithText("Всё совпадает, продолжить").assertDoesNotExist()
        compose.onNodeWithText("Отправить вопрос").assertDoesNotExist()
    }
}
