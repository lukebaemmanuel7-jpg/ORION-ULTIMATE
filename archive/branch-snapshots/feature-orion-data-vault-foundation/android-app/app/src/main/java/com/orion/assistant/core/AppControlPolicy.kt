package com.orion.assistant.core

/** Garde-fous purs, testables, pour les futures actions d'applications tierces. */
object AppControlPolicy {
    val confirmationRequired = setOf(
        "send_message", "make_call", "delete", "purchase", "publish", "share_location",
        "change_security", "grant_permission", "transfer_money", "submit_form"
    )
    private val restrictedAutoTypingPackages = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger",
        "com.facebook.orca", "com.instagram.android", "com.google.android.apps.messaging",
        "com.google.android.gm", "com.android.chrome"
    )
    private val protectedButtonLabels = setOf(
        "send", "envoyer", "publier", "publish", "supprimer", "delete", "effacer",
        "payer", "pay", "acheter", "purchase", "confirmer", "confirm", "transferer",
        "transfer", "partager", "share", "submit", "soumettre", "valider"
    )
    fun mayTypeInto(isPasswordField: Boolean, value: String, packageName: String?): Boolean =
        !isPasswordField && value.length <= 2000 &&
            (packageName == null || packageName !in restrictedAutoTypingPackages)
    fun mayTapLabel(label: String): Boolean {
        val normalized = label.trim().lowercase()
        return protectedButtonLabels.none { normalized == it || normalized.startsWith("$it ") }
    }
    fun requiresUserConfirmation(operation: String): Boolean =
        operation.trim().lowercase() in confirmationRequired
}
