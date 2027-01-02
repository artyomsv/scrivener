package docvault.service.export;

import docvault.service.accesslog.AccessAction;

/** What each action of the access log means in words. The names are those of the action. */
enum LogText {
    LOGIN("Angemeldet", "Logged in"),
    LOGOUT("Abgemeldet", "Logged out"),
    VAULT_CREATED("Tresor angelegt", "Vault created"),
    VAULT_UNLOCKED("Tresor entsperrt", "Vault unlocked"),
    VAULT_UNLOCK_FAILED("Entsperren ohne Erfolg", "Unlock failed"),
    VAULT_LOCKED("Tresor gesperrt", "Vault locked"),
    RECOVERY_KEY_USED("Wiederherstellungsschlüssel verwendet", "Recovery key used"),
    OLD_METHOD_USED(
            "Schlüssel verwendet, der seit einer Wiederherstellung als alt gilt. Ersetzen Sie ihn",
            "A key was used that counts as an old one after a restore. Replace it"),
    METHOD_ADDED("Schlüssel hinzugefügt", "Key added"),
    METHOD_REMOVED("Schlüssel entfernt", "Key removed"),
    VAULT_CODE_REPLACED("Tresorcode ersetzt", "Vault code replaced"),
    RECOVERY_KEY_REPLACED("Wiederherstellungsschlüssel ersetzt", "Recovery key replaced"),
    KEY_CHANGE_STARTED("Wechsel der Schlüssel begonnen", "Change of the keys started"),
    KEY_CHANGE_DONE("Wechsel der Schlüssel beendet", "Change of the keys done"),
    UPLOAD_STORED("Datei gespeichert", "File stored"),
    DOCUMENT_OPENED("Dokument geöffnet", "Document opened"),
    DOCUMENT_DELETED("Dokument gelöscht", "Document deleted"),
    PERIOD_DELETED("Jahr gelöscht", "Year deleted"),
    JOB_PACKET_GIVEN("Daten an eine Verarbeitung übergeben", "Data given to a processing job"),
    CONSENT_GIVEN("Einwilligung erteilt", "Consent given"),
    CONSENT_WITHDRAWN("Einwilligung widerrufen", "Consent withdrawn"),
    AGENT_RUN_STARTED("Frage an die KI gestartet", "Question to the AI started"),
    PROPOSAL_DECIDED("Über einen Vorschlag entschieden", "Proposal decided"),
    RETURN_FROZEN("Erklärung eingefroren", "Return frozen"),
    FROZEN_RETURN_DELETED("Eingefrorene Erklärung gelöscht", "Frozen return deleted"),
    EXPORT_STARTED("Export gestartet", "Export started"),
    ACCOUNT_DELETION_PLANNED("Löschung des Kontos geplant", "Deletion of the account planned"),
    ACCOUNT_DELETION_CANCELLED(
            "Löschung des Kontos abgebrochen", "Deletion of the account cancelled"),
    ACCOUNT_DELETED("Konto gelöscht", "Account deleted"),
    SECURITY_ALARM(
            "Sicherheitsalarm. Wenden Sie sich an den Betreiber",
            "Security alarm. Contact the operator");

    private final String german;
    private final String english;

    LogText(String german, String english) {
        this.german = german;
        this.english = english;
    }

    /** A test compares the two lists, so a new action needs its words. */
    static LogText of(AccessAction action) {
        return valueOf(action.name());
    }

    String german() {
        return german;
    }

    String english() {
        return english;
    }
}
