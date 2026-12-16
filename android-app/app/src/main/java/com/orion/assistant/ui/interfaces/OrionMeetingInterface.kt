package com.orion.assistant.ui.interfaces

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.orion.assistant.OrionAgentWorkScheduler
import com.orion.assistant.OrionApplication
import com.orion.assistant.core.OrionAgentOrganization
import com.orion.assistant.core.OrionAgentTaskStatus
import com.orion.assistant.ui.design.OrionColors
import com.orion.assistant.ui.design.OrionComponents
import com.orion.assistant.ui.design.OrionDrawables
import com.orion.assistant.ui.design.OrionSpacing
import com.orion.assistant.ui.design.OrionTypography
import com.orion.assistant.ui.design.dp
import com.orion.assistant.ui.design.orionText
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Think Tank — submits bounded department missions to the existing encrypted
 * CORE queue. It does not fabricate agent dialogue or claim synchronous consensus.
 */
object OrionMeetingInterface {
    private val missionExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "orion-think-tank-submit").apply { isDaemon = true }
    }

    fun build(context: Context): View {
        val scroll = ScrollView(context).apply {
            setBackgroundColor(OrionColors.Void)
            isFillViewport = true
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S4),
                context.dp(OrionSpacing.S5), context.dp(OrionSpacing.S6))
        }
        root.addView(orionText(context, "THINK TANK", OrionTypography.H1, OrionColors.Text))
        root.addView(OrionComponents.cardInfo(
            context,
            "CONSULTATION COORDONNÉE PAR LE CORE",
            "Soumettez un objectif aux départements sélectionnés. Le CORE crée des missions persistantes, puis WorkManager les exécute via les fournisseurs configurés. Les avis apparaissent dans les résultats des missions : aucune conversation simultanée fictive n'est affichée."
        ))

        val app = context.applicationContext as? OrionApplication
        if (app == null) {
            root.addView(OrionComponents.cardInfo(
                context, "RUNTIME INDISPONIBLE",
                "Le runtime des agents ORION n'est pas accessible depuis cette interface."
            ))
            scroll.addView(root)
            return scroll
        }

        val providerBindings = runCatching { app.agentRuntime.providerRegistry.bindings() }.getOrDefault(emptyList())
        val executableAgentIds = providerBindings.map { it.agentId }.toSet()
        root.addView(OrionComponents.sectionTitle(context, "FOURNISSEURS D'AGENTS"))
        root.addView(OrionComponents.cardInfo(
            context,
            "${providerBindings.size} AGENT(S) AVEC FOURNISSEUR",
            if (providerBindings.isEmpty()) {
                "Aucun fournisseur n'est enregistré. Les missions ne pourront pas être exécutées."
            } else {
                providerBindings.sortedBy { it.agentId }.joinToString("\\n") {
                    "• ${it.agentId} — ${it.providerId} / ${it.modelId}"
                }
            }
        ))

        root.addView(OrionComponents.sectionTitle(context, "DÉPARTEMENTS CONSULTÉS"))
        val selectableTeams = OrionAgentOrganization.teams().filterNot { it.independent }
        val selectors = linkedMapOf<String, CheckBox>()
        selectableTeams.forEach { team ->
            val lead = OrionAgentOrganization.agent(team.departmentLeadId)
            val check = CheckBox(context).apply {
                text = "${team.displayName}\n${lead?.responsibility.orEmpty()}"
                setTextColor(OrionColors.TextDim)
                textSize = 13f
                isChecked = team.id in setOf("core-01", "mind-01", "nexus-01", "android-01") &&
                    team.departmentLeadId in executableAgentIds
                isEnabled = team.departmentLeadId in executableAgentIds
                buttonTintList = android.content.res.ColorStateList.valueOf(OrionColors.Accent)
                setPadding(context.dp(OrionSpacing.S2), context.dp(OrionSpacing.S1),
                    context.dp(OrionSpacing.S2), context.dp(OrionSpacing.S1))
            }
            selectors[team.id] = check
            root.addView(check)
        }

        root.addView(OrionComponents.sectionTitle(context, "OBJECTIF DE LA CONSULTATION"))
        val objective = EditText(context).apply {
            hint = "Décrivez la question, le contexte, les contraintes et le résultat attendu…"
            setHintTextColor(OrionColors.Muted)
            setTextColor(OrionColors.Text)
            textSize = 15f
            gravity = Gravity.TOP or Gravity.START
            minLines = 4
            maxLines = 8
            setPadding(context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3),
                context.dp(OrionSpacing.S4), context.dp(OrionSpacing.S3))
            background = OrionDrawables.card(fill = OrionColors.Panel, stroke = OrionColors.BorderStrong)
        }
        root.addView(objective, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = context.dp(OrionSpacing.S3)
        })

        val feedback = TextView(context).apply {
            setTextColor(OrionColors.Cyan)
            textSize = 13f
            setPadding(0, context.dp(OrionSpacing.S2), 0, context.dp(OrionSpacing.S2))
        }
        lateinit var submit: Button
        submit = Button(context).apply {
            text = "LANCER LA CONSULTATION"
            minHeight = context.dp(OrionSpacing.TouchMin)
            setOnClickListener {
                val prompt = objective.text?.toString()?.trim().orEmpty()
                val selected = selectors.filterValues { it.isChecked }.keys.toList()
                when {
                    prompt.isBlank() -> feedback.text = "Décrivez d'abord l'objectif de la consultation."
                    prompt.length > 12_000 -> feedback.text = "La consultation dépasse la limite de 12 000 caractères."
                    selected.isEmpty() -> feedback.text = "Sélectionnez au moins un département."
                    else -> {
                        val title = prompt.lineSequence().firstOrNull().orEmpty().take(120)
                            .ifBlank { "Consultation Think Tank" }
                        val eligible = selected.filter { teamId ->
                            OrionAgentOrganization.team(teamId)?.departmentLeadId in executableAgentIds
                        }
                        if (eligible.isEmpty()) {
                            feedback.text = "Aucun des départements sélectionnés ne possède de fournisseur enregistré."
                            return@setOnClickListener
                        }
                        submit.isEnabled = false
                        feedback.text = "Enregistrement des missions dans la file chiffrée…"
                        missionExecutor.execute {
                            val queued = eligible.count { teamId ->
                                runCatching {
                                    app.agentRuntime.orchestrator.submitMission(
                                        id = UUID.randomUUID().toString(),
                                        teamId = teamId,
                                        title = title,
                                        objective = prompt
                                    )
                                }.getOrDefault(false)
                            }
                            if (queued > 0) {
                                runCatching { OrionAgentWorkScheduler.schedule(context.applicationContext) }
                            }
                            feedback.post {
                                submit.isEnabled = true
                                feedback.text = if (queued > 0) {
                                    "$queued/${eligible.size} mission(s) enregistrée(s) dans la file chiffrée du CORE. Exécution asynchrone ; rouvrez le Think Tank pour actualiser les états."
                                } else {
                                    "Aucune mission n'a été ajoutée. Vérifiez le runtime et le journal des tâches."
                                }
                            }
                        }
                    }
                }
            }
        }
        root.addView(submit)
        root.addView(feedback)

        root.addView(OrionComponents.sectionTitle(context, "FILE DES MISSIONS"))
        val queue = runCatching { app.agentRuntime.taskStore.snapshot() }.getOrNull()
        if (queue == null) {
            root.addView(OrionComponents.cardInfo(
                context, "FILE INDISPONIBLE",
                "Le journal chiffré des missions n'a pas pu être lu."
            ))
        } else {
            val active = queue.filter { it.status in setOf(
                OrionAgentTaskStatus.QUEUED,
                OrionAgentTaskStatus.RUNNING,
                OrionAgentTaskStatus.WAITING_CHILDREN,
                OrionAgentTaskStatus.SUSPENDED
            ) }
            root.addView(OrionComponents.cardInfo(
                context,
                "${active.size} MISSION(S) ACTIVE(S) · ${queue.size} AU TOTAL",
                "En attente : ${queue.count { it.status == OrionAgentTaskStatus.QUEUED }} · En cours : ${queue.count { it.status == OrionAgentTaskStatus.RUNNING }} · Enfants : ${queue.count { it.status == OrionAgentTaskStatus.WAITING_CHILDREN }} · Terminées : ${queue.count { it.status == OrionAgentTaskStatus.COMPLETED }} · Échecs : ${queue.count { it.status == OrionAgentTaskStatus.FAILED || it.status == OrionAgentTaskStatus.BLOCKED }}"
            ))
            queue.sortedByDescending { it.updatedAtEpochMillis }.take(8).forEach { task ->
                val team = OrionAgentOrganization.team(task.teamId)?.displayName ?: task.teamId
                root.addView(OrionComponents.cardInfo(
                    context,
                    task.title,
                    "$team · ${task.status.name}\n${task.output?.take(280).orEmpty().ifBlank { task.errorCode ?: "Aucun résultat disponible pour le moment." }}"
                ))
            }
        }

        scroll.addView(root)
        return scroll
    }
}
