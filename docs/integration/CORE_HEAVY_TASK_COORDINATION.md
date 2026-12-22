# CORE — coordination des opérations lourdes

Le CORE Android enveloppe maintenant les générations de modèle dans un coordinateur partagé : une seule opération lourde active et au plus une opération en attente. Le surplus est rejeté, les appels imbriqués du même thread sont réentrants et les attentes interrompues sont retirées.

Les adaptateurs non liés au modèle peuvent utiliser `OrionCore.executeHeavyTask(name) { ... }`. Cela ne prouve pas encore que tous les adaptateurs OCR, synchronisation, restauration et import l'utilisent ; AI Studio doit identifier les voies qui restent hors du coordinateur.
