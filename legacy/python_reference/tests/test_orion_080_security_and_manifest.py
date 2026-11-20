from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[3]
APP = ROOT / "android-app" / "app"
JAVA = APP / "src/main/java"


def test_manifest_components_resolve_to_project_classes():
    manifest = ET.parse(APP / "src/main/AndroidManifest.xml").getroot()
    android = "{http://schemas.android.com/apk/res/android}"
    application = manifest.find("application")
    for tag in ("activity", "service", "receiver"):
        for node in application.findall(tag):
            name = node.attrib.get(android + "name", "")
            if not name or name.startswith("android."):
                continue
            if name.startswith("."):
                package = "com.orion.assistant"
                name = package + name
            path = JAVA / (name.replace(".", "/") + ".kt")
            assert path.is_file(), f"Manifest component missing source: {name}"


def test_http_cleartext_is_disabled_and_network_search_requires_https():
    manifest = ET.parse(APP / "src/main/AndroidManifest.xml").getroot()
    android = "{http://schemas.android.com/apk/res/android}"
    app = manifest.find("application")
    assert app.attrib.get(android + "usesCleartextTraffic") == "false"
    client = (JAVA / "com/orion/assistant/core/WebSearchClient.kt").read_text()
    assert 'uri.scheme != "https"' in client
    assert "uri.userInfo != null" in client


def test_accessibility_guards_are_applied_inside_service_methods():
    service = (JAVA / "com/openjarvis/accessibility/JarvisAccessibilityService.kt").read_text()
    policy = (JAVA / "com/openjarvis/accessibility/AppControlPolicy.kt").read_text()
    assert "AppControlPolicy.mayTapLabel(text)" in service
    assert "AppControlPolicy.mayTypeInto(focused.isPassword, text, activePackage)" in service
    assert "transfer_money" in policy
    assert "purchase" in policy
    assert "send_message" in policy
