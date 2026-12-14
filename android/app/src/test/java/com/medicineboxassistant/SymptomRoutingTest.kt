package com.medicineboxassistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SymptomRoutingTest {
    @Test fun detectsSuspectedFractureWithoutTreatingNegationAsConfirmation() {
        assertTrue(reportsSuspectedFracture("болит нога, как будто ее сломала"))
        assertTrue(reportsSuspectedFracture("подозреваю перелом руки"))
        assertFalse(reportsSuspectedFracture("врач сказал, что перелома нет"))
    }
    @Test fun matchesOnlyExplicitIndicationsForRecognizedComplaints() {
        val indications = "Головная и зубная боль"
        assertTrue(matchesIndications("Болит голова", indications))
        assertTrue(matchesIndications("болит голова. да, похоже. как будто что-то давит", "в том числе головная, зубная боль"))
        assertFalse(matchesIndications("Понос, болит живот", indications))
        assertFalse(matchesIndications("Болит голова и тошнит", indications))
        assertFalse(matchesIndications("Голова не болит", indications))
    }

    @Test fun distinguishesAnInventoryRequestFromASymptomQuestion() {
        assertTrue(isCabinetInventoryQuestion("Какие лекарства есть дома?"))
        assertFalse(isCabinetInventoryQuestion("Понос, сейчас начался, болит живот"))
        assertFalse(isCabinetInventoryQuestion("Какие лекарства есть дома от боли в животе?"))
    }

    @Test fun recognizesReportedUrgentParaphrases() {
        listOf(
            "Голова заболела как удар, боль невыносимая",
            "Болит грудь, не хватает воздуха",
            "При боли в пояснице онемела промежность и потерял контроль мочеиспускания",
            "Болит голова. Внезапно и сразу очень сильно",
            "идет кровь из горла",
            "Изо рта идёт кровь",
            "В горле кровотечение",
            "Горло сильно кровоточит",
            "Сначала першило, но теперь во рту кровь",
        ).forEach { assertTrue(it, hasUrgentSymptom(it)) }
    }

    @Test fun distinguishesNegatedOrHypotheticalSymptoms() {
        listOf(
            "Я не задыхаюсь, просто кашляю",
            "Нет отёка губ, просто сыпь",
            "Что делать, если опухли губы?",
            "Нет крови",
            "Не идёт кровь из горла",
            "Крови из горла нет",
            "Если изо рта пошла кровь, что делать?",
        ).forEach { assertFalse(it, hasUrgentSymptom(it)) }
    }

    @Test fun clarifiesHeadPressureAndAvoidsRepeatingKnownDetails() {
        assertTrue(symptomClarification("Давит в висках").isNotBlank())
        assertTrue(symptomClarification("Болит голова постепенно, как обычно, уже 2 часа").isBlank())
    }
}
