from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[3]
APP = ROOT / "android-app" / "app"


def test_reminders_restore_after_reboot_and_package_update():
    manifest = ET.parse(APP / "src/main/AndroidManifest.xml").getroot()
    android = "{http://schemas.android.com/apk/res/android}"
    permissions = {node.attrib.get(android + "name") for node in manifest.findall("uses-permission")}
    assert "android.permission.RECEIVE_BOOT_COMPLETED" in permissions
    receivers = manifest.find("application").findall("receiver")
    boot = [r for r in receivers if r.attrib.get(android + "name") == "com.orion.assistant.ReminderBootReceiver"]
    assert boot and boot[0].attrib.get(android + "exported") == "false"
    actions = {a.attrib.get(android + "name") for a in boot[0].find("intent-filter").findall("action")}
    assert "android.intent.action.BOOT_COMPLETED" in actions
    assert "android.intent.action.MY_PACKAGE_REPLACED" in actions
    scheduler = (APP / "src/main/java/com/orion/assistant/core/ReminderScheduler.kt").read_text()
    assert "restorePending()" in scheduler
    assert "setAndAllowWhileIdle" in scheduler


def test_fired_reminders_are_removed_and_notification_permission_is_safe():
    receiver = (APP / "src/main/java/com/orion/assistant/ReminderReceiver.kt").read_text()
    assert "ReminderScheduler.removePersisted(context, id)" in receiver
    assert "runCatching { manager.notify(id, notification) }" in receiver


def test_web_search_is_reachable_from_the_current_compose_activity_and_https_only():
    client = (APP / "src/main/java/com/orion/assistant/core/WebSearchClient.kt").read_text()
    activity = (APP / "src/main/java/com/orion/assistant/MainActivity.kt").read_text()
    assert '"https://html.duckduckgo.com/html/"' in client
    assert 'uri.scheme != "https"' in client
    assert "webSearchClient.search(query)" in activity
    assert "Page.WEB" in activity
    assert "RECHERCHER" in activity


def test_version_and_jsoup_dependency():
    gradle = (APP / "build.gradle.kts").read_text()
    assert 'versionName = "0.8.2-dev"' in gradle
    assert "versionCode = 16" in gradle
    assert 'org.jsoup:jsoup:1.18.3' in gradle


def test_gguf_import_has_size_and_free_space_guards():
    store = (APP / "src/main/java/com/orion/assistant/core/GgufModelStore.kt").read_text()
    assert "MAX_MODEL_BYTES = 2L * 1024 * 1024 * 1024" in store
    assert "MIN_FREE_BYTES = 512L * 1024 * 1024" in store
    assert "copied <= MAX_MODEL_BYTES" in store
    assert "dir.usableSpace > MIN_FREE_BYTES" in store
    assert "dir.usableSpace >= MIN_FREE_BYTES" in store


def test_native_llama_batch_supports_full_context_with_bounded_microbatch():
    native = (APP / "src/main/cpp/native-lib.cpp").read_text()
    assert "cp.n_batch = 1024" in native
    assert "cp.n_ubatch = 128" in native
