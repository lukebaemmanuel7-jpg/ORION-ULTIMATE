# CORE — coordination des opérations lourdes

Le CORE Android enveloppe maintenant les générations de modèle dans un coordinateur partagé : une seule opération lourde active et au plus une opération en attente. Le surplus est rejeté, les appels imbriqués du même thread sont réentrants et les attentes interrompues sont retirées.

Les adaptateurs non liés au modèle peuvent utiliser `OrionCore.executeHeavyTask(name) { ... }`. Cela ne prouve pas encore que tous les adaptateurs OCR, synchronisation, restauration et import l'utilisent ; AI Studio doit identifier les voies qui restent hors du coordinateur.


## Raccordement des opérations Android
- L'extraction DOCX/XLSX/PPTX, PDF et images dans l'import de documents Android passe maintenant par `OrionCore.executeHeavyTask("document.extract")`.
- Les générations du modèle restent enveloppées par le même coordinateur de cette instance CORE.
- La lecture du fichier et la persistance DATA restent hors de la section critique ; seule l'extraction/parsing potentiellement coûteuse est admise par le coordinateur.
- Les workers WorkManager (sauvegardes, veille, audits) et les traitements exécutés dans d'autres processus ne partagent pas encore cette instance. Ne pas les déclarer couverts.
