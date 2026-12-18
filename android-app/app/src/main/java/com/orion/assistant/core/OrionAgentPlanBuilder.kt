package com.orion.assistant.core

import java.text.Normalizer

/**
 * Conservative, deterministic intent-to-plan adapter for the installed
 * specialist set. It adds bounded memory/research tasks, routes explicit learning
 * requests to the pedagogy specialist, and registers Watchtower sources only for
 * clear monitoring requests. This is not an LLM planner and never invents agents.
 */
object OrionAgentPlanBuilder {
    fun build(request: String): OrionAgentPlan {
        val original = request.trim()
        require(original.isNotEmpty()) { "La demande ne peut pas être vide." }
        require(original.length <= MAX_REQUEST_CHARACTERS) { "La demande dépasse la limite autorisée." }

        val normalized = normalize(original)
        // A persona name is not an address by itself. Only treat it as an
        // explicit recipient when it opens the request ("THOTH, ...") or follows
        // a clear address verb ("demande à THOTH", "consulte ATHENA", ...).
        // Neutral mentions remain context and must not hijack domain routing.
        val explicitlyRequestedAgent = findExplicitlyAddressedAgent(normalized)
        val tasks = mutableListOf<OrionAgentTask>()
        val dependencies = linkedSetOf<String>()

        if (explicitlyRequestedAgent != "mnemosyne" && MEMORY_INTENT.any { matchesIntent(normalized, it) }) {
            tasks += OrionAgentTask(
                id = "retrieve-memory",
                agentId = OrionBuiltInSpecialists.MNEMOSYNE,
                instruction = "Retrouver les éléments pertinents dans la mémoire ORION pour cette demande : $original"
            )
            dependencies += "retrieve-memory"
        }

        if (explicitlyRequestedAgent != "seshat" && RESEARCH_INTENT.any { matchesIntent(normalized, it) }) {
            tasks += OrionAgentTask(
                id = "research-web",
                agentId = OrionBuiltInSpecialists.RESEARCH,
                instruction = original
            )
            dependencies += "research-web"
        }

        if (WATCH_INTENT.any { matchesIntent(normalized, it) }) {
            tasks += OrionAgentTask(
                id = "register-watches",
                agentId = OrionBuiltInSpecialists.WATCHTOWER,
                instruction = original
            )
            dependencies += "register-watches"
        }

        // When HARMONIA is explicitly addressed, named peer agents become
        // bounded upstream tasks. HARMONIA then synthesizes their actual
        // outputs instead of being asked to coordinate agents that never ran.
        if (explicitlyRequestedAgent == "harmonia") {
            val alreadyPlannedAgents = tasks.mapTo(mutableSetOf()) { it.agentId }
            val namedPeers = findExplicitlyCoordinatedPeers(normalized)
                .filter { it != "harmonia" && it !in alreadyPlannedAgents }
                .distinct()
            namedPeers.forEach { agentId ->
                val taskId = "coordinate-$agentId"
                tasks += OrionAgentTask(
                    id = taskId,
                    agentId = agentId,
                    instruction = original
                )
                dependencies += taskId
            }
        }

        val finalAgent = explicitlyRequestedAgent ?: when {
            SKILL_INTENT.any { matchesIntent(normalized, it) } -> "hephaestus"
            ENGINEERING_INTENT.any { matchesIntent(normalized, it) } -> "hephaestus"
            SECURITY_INTENT.any { matchesIntent(normalized, it) } -> "argus"
            QUALITY_INTENT.any { matchesIntent(normalized, it) } -> "hygieia"
            ARCHITECTURE_INTENT.any { matchesIntent(normalized, it) } -> "horus"
            SYSTEMS_INTENT.any { matchesIntent(normalized, it) } -> "ptah"
            STRATEGY_INTENT.any { matchesIntent(normalized, it) } -> "athena"
            COORDINATION_INTENT.any { matchesIntent(normalized, it) } -> "harmonia"
            EDUCATION_INTENT.any { matchesIntent(normalized, it) } -> "apollo"
            SECRETARIAL_INTENT.any { matchesIntent(normalized, it) } -> "hermes"
            COMMUNICATION_INTENT.any { matchesIntent(normalized, it) } -> "iris"
            GOVERNANCE_INTENT.any { matchesIntent(normalized, it) } -> "maat"
            CREATIVE_INTENT.any { matchesIntent(normalized, it) } -> "isis"
            SCHEDULING_INTENT.any { matchesIntent(normalized, it) } -> "kronos"
            RESOURCE_INTENT.any { matchesIntent(normalized, it) } -> "demeter"
            INFRASTRUCTURE_INTENT.any { matchesIntent(normalized, it) } -> "talos"
            CONVERSATION_INTENT.any { matchesIntent(normalized, it) } -> "bes"
            THOTH_SOLVE_INTENT.any { matchesIntent(normalized, it) } -> OrionBuiltInSpecialists.THOTH
            TEACHING_INTENT.any { matchesIntent(normalized, it) } -> OrionBuiltInSpecialists.PEDAGOGY
            THOTH_EXERCISE_INTENT.any { matchesIntent(normalized, it) } -> OrionBuiltInSpecialists.THOTH
            THOTH_DOMAIN_INTENT.any { matchesIntent(normalized, it) } -> OrionBuiltInSpecialists.THOTH
            PEDAGOGY_INTENT.any { matchesIntent(normalized, it) } -> OrionBuiltInSpecialists.PEDAGOGY
            else -> OrionBuiltInSpecialists.CONVERSATION
        }
        tasks += OrionAgentTask(
            id = "synthesize-response",
            agentId = finalAgent,
            instruction = original,
            dependsOn = dependencies
        )
        return OrionAgentPlan(tasks)
    }

    private fun findExplicitlyAddressedAgent(normalized: String): String? {
        val tokens = normalized.split(' ')
        val addressVerbs = setOf("demande", "parle", "consulte", "interroge", "sollicite", "contacte")
        val matches = PERSONA_INTENTS.flatMap { (name, agentId) ->
            tokens.indices.mapNotNull { position ->
                if (tokens[position] != name) return@mapNotNull null
                val opensRequest = position == 0
                val followsAddressVerb = (position >= 1 && tokens[position - 1] in addressVerbs) ||
                    (position >= 2 && tokens[position - 1] == "a" && tokens[position - 2] in addressVerbs)
                val followsDirectAddressPhrase = position >= 3 &&
                    tokens.subList(position - 3, position) == listOf("adresse", "toi", "a")
                if (opensRequest || followsAddressVerb || followsDirectAddressPhrase) {
                    position to agentId
                } else null
            }
        }
        return matches.minByOrNull { it.first }?.second
    }

    private fun findExplicitlyCoordinatedPeers(normalized: String): List<String> {
        val tokens = normalized.split(' ')
        val coordinationVerbs = setOf("coordonne", "coordonner", "coordonnez")
        val personaByName = PERSONA_INTENTS
            .filterNot { it.second == "harmonia" }
            .toMap()
        val peers = mutableListOf<String>()

        tokens.indices
            .filter { tokens[it] in coordinationVerbs }
            .forEach { verbPosition ->
                var cursor = verbPosition + 1
                if (tokens.getOrNull(cursor) == "avec") cursor++
                while (cursor < tokens.size) {
                    val peer = personaByName[tokens[cursor]] ?: break
                    peers += peer
                    cursor++
                    val separator = tokens.getOrNull(cursor)
                    if (separator != "et" && separator != "avec") break
                    cursor++
                }
            }
        return peers.distinct()
    }

    private fun matchesIntent(normalized: String, intent: String): Boolean {
        if (intent.contains(' ')) return normalized.contains(intent)
        return Regex("(^| )${Regex.escape(intent)}($| )").containsMatchIn(normalized)
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private val PERSONA_INTENTS = listOf(
        "athena" to "athena",
        "hephaestus" to "hephaestus",
        "argus" to "argus",
        "hygieia" to "hygieia",
        "horus" to "horus",
        "ptah" to "ptah",
        "thoth" to "thoth",
        "seshat" to "seshat",
        "mnemosyne" to "mnemosyne",
        "sophia" to "sophia",
        "apollo" to "apollo",
        "hermes" to "hermes",
        "iris" to "iris",
        "maat" to "maat",
        "isis" to "isis",
        "bes" to "bes",
        "kronos" to "kronos",
        "demeter" to "demeter",
        "talos" to "talos",
        "harmonia" to "harmonia"
    )

    private val SKILL_INTENT = listOf(
        "cree une competence", "creer une competence", "propose une competence",
        "cree une skill", "creer une skill", "propose une skill"
    )

    private val ENGINEERING_INTENT = listOf(
        "code source", "ecrire du code", "programmer", "programme informatique",
        "developpe logiciel", "developper logiciel", "developpement logiciel",
        "corrige ce code", "corriger ce code", "bug", "erreur kotlin", "erreur python",
        "architecture logicielle", "implementation android", "api kotlin", "script python",
        "classe kotlin", "fonction kotlin", "application android",
        "buildozer", "gradle", "compiler", "compilation android", "build apk",
        "construire apk", "apk android", "developpe orion", "developpement orion"
    )

    private val SECURITY_INTENT = listOf(
        "audit de securite", "analyse de securite", "risque de securite",
        "permissions android", "surface d attaque", "protection des donnees",
        "vulnerabilite", "securiser"
    )

    private val QUALITY_INTENT = listOf(
        "teste ce code", "tests unitaires", "plan de tests", "validation logicielle",
        "regression", "qualite du code", "verifie les tests"
    )

    private val ARCHITECTURE_INTENT = listOf(
        "architecture technique", "architectures techniques", "architecture systeme", "architectures systemes", "choix technologique",
        "compatibilite technique", "comparaison des architectures"
    )

    private val SYSTEMS_INTENT = listOf(
        "conception systeme", "ingenierie systeme", "conception materielle",
        "integration des composants", "conception electronique"
    )

    private val EDUCATION_INTENT = listOf(
        "orientation scolaire", "orientation universitaire", "bourse etudes",
        "candidature universitaire", "parcours de formation", "choisir une filiere"
    )

    private val SECRETARIAL_INTENT = listOf(
        "organise mes taches", "redige un email", "prepare un courrier",
        "compte rendu", "organise mon agenda", "classe ces informations"
    )

    private val COMMUNICATION_INTENT = listOf(
        "reformule ce message", "adapte ce message", "communication diplomatique",
        "reponse professionnelle", "comment repondre a"
    )

    private val GOVERNANCE_INTENT = listOf(
        "conformite", "regles et autorisations", "controle des permissions",
        "audit de conformite", "traçabilite", "gouvernance"
    )

    private val CREATIVE_INTENT = listOf(
        "idee creative", "concept creatif", "idee de design",
        "direction artistique", "concept visuel", "brainstorming creatif"
    )

    private val SCHEDULING_INTENT = listOf(
        "planifie mon", "planification", "echeance", "calendrier",
        "rappel de", "organise mon emploi du temps"
    )

    private val RESOURCE_INTENT = listOf(
        "budget", "suivi des depenses", "optimisation des ressources",
        "gestion des ressources", "consommation de ressources"
    )

    private val INFRASTRUCTURE_INTENT = listOf(
        "etat du serveur", "infrastructure", "diagnostic appareil",
        "etat du telephone", "configuration termux", "etat du systeme"
    )

    private val STRATEGY_INTENT = listOf(
        "strategie", "strategique", "aide moi a choisir", "aide a choisir",
        "compare les options", "avantages et inconvenients", "prise de decision",
        "analyse decisionnelle", "plan d action", "orientation strategique"
    )

    private val COORDINATION_INTENT = listOf(
        "coordonne les agents", "coordination des agents", "repartis les taches",
        "harmonise les resultats", "coordonne cette mission", "synchronise les agents"
    )

    private val CONVERSATION_INTENT = listOf(
        "discutons", "parlons", "conversation libre", "raconte moi une blague",
        "bes discute", "bes parle"
    )

    private val MEMORY_INTENT = listOf(
        "souviens", "rappelle", "memoire", "historique", "notes", "deja dit",
        "deja parle", "ce que je t ai dit", "ma preference", "mes preferences"
    )

    private val TEACHING_INTENT = listOf(
        "apprends moi", "enseigne", "cours de", "lecon",
        "explique le cours", "fiche de revision", "revision guidee", "quiz", "flashcard"
    )

    private val THOTH_SOLVE_INTENT = listOf(
        "calcule", "calculer", "calcul de", "combien font", "combien fait",
        "resous", "resoudre", "convertis", "conversion de", "determine la valeur",
        "trouve la valeur", "derivee de", "integrale de", "resoudre l equation"
    )

    private val THOTH_EXERCISE_INTENT = listOf(
        "exercice de maths", "exercice de mathematique", "exercice de physique",
        "exercice de chimie", "probleme de mathematique", "probleme de physique",
        "probleme de chimie"
    )

    private val THOTH_DOMAIN_INTENT = listOf(
        "mathematiques", "mathematique", "maths", "equation", "equations",
        "trigonometrie", "geometrie", "statistique", "probabilite",
        "physique", "chimie", "electricite", "loi d ohm", "masse molaire"
    )

    private val PEDAGOGY_INTENT = listOf(
        "exercice", "corrige mon", "corriger un exercice", "methode de resolution",
        "explique la notion", "fiche de revision"
    )

    private val WATCH_INTENT = listOf(
        "surveille", "surveillance", "veille web", "veille cette page",
        "suis cette page", "alerte moi quand", "alerte des que",
        "suivi automatique", "surveiller les mises a jour", "surveille les mises a jour"
    )

    private val RESEARCH_INTENT = listOf(
        "recherche", "cherche sur internet", "sur le web", "en ligne",
        "actualite", "recent", "source", "verifie les informations",
        "compare les sources", "recherche web"
    )

    private const val MAX_REQUEST_CHARACTERS = 8_192
}
