# Correctif natif ORION — 6 novembre 2026

Le correctif de compatibilité llama.cpp modifie l'appel à `llama_memory_clear` dans `android-app/app/src/main/cpp/native-lib.cpp`.

Ancienne signature (incompatible avec llama.cpp b5600) :

```cpp
llama_memory_clear(llama_get_memory(g_ctx), true);
```

Signature corrigée :

```cpp
llama_memory_clear(llama_get_memory(g_ctx));
```

Les autres sources déjà intégrées dans cette archive sont conservées. La correction n'est pas une preuve de compilation : le workflow GitHub Actions doit encore compiler l'APK et les essais sur appareil restent à effectuer.
