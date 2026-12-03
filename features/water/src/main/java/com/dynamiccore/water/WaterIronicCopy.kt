package com.dynamiccore.water

internal data class WaterCopyPair(
    val title: String,
    val message: String
)

internal object WaterIronicCopy {
    fun reminderCopy(snapshot: WaterSnapshot, missedYesterday: Boolean): WaterCopyPair {
        if (missedYesterday || snapshot.missedDayNoticePending) {
            val lost = snapshot.lostStreakDays
            val message = if (lost > 1) {
                "Hai incenerito $lost giorni di serie per non bere un bicchiere. Il gufo ti osserva deluso: oggi si riparte da zero."
            } else {
                "Ieri l'hai ignorato alla grande. Serie azzerata per punizione idrica: vedi di farti perdonare oggi."
            }
            return WaterCopyPair(
                title = "Serie incenerita 💀",
                message = message
            )
        }

        val ignored = snapshot.ignoredRemindersCount
        if (ignored >= 3) {
            return WaterCopyPair(
                title = "Praticamente sei un cactus 🌵",
                message = "$ignored promemoria ignorati di fila. Siamo a ${snapshot.intakeMl}/${snapshot.goalMl} ml: muoviti prima che serva l'irrigazione automatica."
            )
        }
        if (ignored == 2) {
            return WaterCopyPair(
                title = "Secondo avviso ignorato 👀",
                message = "Anche questo lo rimandi? ${snapshot.intakeMl}/${snapshot.goalMl} ml oggi: un sorso non morde mica."
            )
        }
        if (ignored == 1) {
            return WaterCopyPair(
                title = "In ritardo col bicchiere ⏳",
                message = "Hai saltato l'ultimo promemoria e sei fermo a ${snapshot.intakeMl}/${snapshot.goalMl} ml. Bevi adesso."
            )
        }

        if (snapshot.streakDays >= 3) {
            return WaterCopyPair(
                title = "Non rovinare ${snapshot.streakDays} giorni 🔥",
                message = "La serie di ${snapshot.streakDays} giorni regge, ma mancano ${ (snapshot.goalMl - snapshot.intakeMl).coerceAtLeast(0) } ml per salvarla anche oggi."
            )
        }

        return WaterCopyPair(
            title = "Pausa acqua 💧",
            message = "Sei a ${snapshot.intakeMl} di ${snapshot.goalMl} ml oggi. Alza il bicchiere prima che inizi la predica."
        )
    }

    fun streakHeadline(snapshot: WaterSnapshot): String = when {
        snapshot.missedDayNoticePending || snapshot.lostStreakDays > 0 ->
            if (snapshot.lostStreakDays > 1) {
                "Serie da ${snapshot.lostStreakDays} giorni azzerata 💀"
            } else {
                "Serie persa · Punizione attiva 💀"
            }
        snapshot.streakDays >= 7 -> "${snapshot.streakDays} giorni di fuoco 🔥"
        snapshot.streakDays >= 3 -> "${snapshot.streakDays} giorni consecutivi 🔥"
        snapshot.streakDays == 1 -> "1 giorno in serie · Non montarti la testa"
        snapshot.goalReached -> "Obiettivo di oggi salvato 🔥"
        else -> "0 giorni di serie · Ancora tutto da dimostrare"
    }

    fun streakSubcopy(snapshot: WaterSnapshot): String = when {
        snapshot.missedDayNoticePending || snapshot.lostStreakDays > 0 ->
            if (snapshot.lostStreakDays > 1) {
                "Ieri hai saltato l'obiettivo e ${snapshot.lostStreakDays} giorni di fatica sono finiti nel deserto. Tocca riconquistarli da zero."
            } else {
                "Ieri sei rimasto a secco: niente medaglia, serie azzerata e occhiataccia passivo-aggressiva fino a fine giornata."
            }
        snapshot.ignoredRemindersCount >= 2 && !snapshot.goalReached ->
            "Hai già ignorato ${snapshot.ignoredRemindersCount} promemoria oggi. Le tue piante hanno più disciplina di te."
        snapshot.ignoredRemindersCount == 1 && !snapshot.goalReached ->
            "Un promemoria ignorato oggi: recupero ancora possibile se bevi prima del prossimo richiamo."
        snapshot.goalReached && snapshot.streakDays >= 5 ->
            "Serie da ${snapshot.streakDays} giorni blindata. Per oggi persino i tuoi reni ti applaudono in piedi."
        snapshot.goalReached ->
            "Obiettivo giornaliero centrato! Serie al sicuro fino a mezzanotte, non sparire domani."
        snapshot.streakDays >= 3 ->
            "Ottimo passo, ma mancano ancora ${(snapshot.goalMl - snapshot.intakeMl).coerceAtLeast(0)} ml: se molli stasera riparti da zero."
        snapshot.streakDays in 1..2 ->
            "Bene per ora, ma due gocce non fanno estate. Completa i ${snapshot.goalMl} ml per tenere viva la fiamma."
        snapshot.intakeMl > 0 ->
            "Hai già iniziato (${snapshot.intakeMl} ml). Chiudi almeno a ${snapshot.goalMl} ml per accendere la prima fiamma."
        else ->
            "Zero ml registrati finora. Bevi il primo bicchiere prima che arrivi il promemoria sarcastico."
    }

    fun celebrationTitle(streakDays: Int): String = when {
        streakDays >= 7 -> "SERIE INARRESTABILE · $streakDays GIORNI"
        streakDays >= 2 -> "SERIE SALVA · $streakDays GIORNI"
        else -> "OBIETTIVO RAGGIUNTO!"
    }

    fun celebrationSubtitle(streakDays: Int): String = when {
        streakDays >= 7 -> "Neanche un cammello ti sta dietro. La fiamma brucia altissima."
        streakDays >= 2 -> "Il gufo dell'idratazione approva con un cenno solenne. Continua così."
        else -> "Primo mattone posato! Domani niente scuse o si torna nel deserto."
    }
}
