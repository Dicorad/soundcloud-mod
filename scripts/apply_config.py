#!/usr/bin/env python3
"""Подставляет локальные значения из config.properties в рабочее дерево sc_ui_src."""

import argparse
import html
import re
from pathlib import Path

STRING_KEYS = {
    "client_id": "client_id",
    "client_id_expiring": "client_id_expiring",
    "google_api_key": "google_api_key",
    "firestore_api_key": "firestore_api_key",
    "firestore_app_id": "firestore_app_id",
    "firebase_database_url": "firebase_database_url",
    "sentry_dsn": "sentry_dsn",
    "segment_write_key_new_source": "segment_write_key_new_source",
    "statsig_client_id": "statsig_client_id",
    "datadome_client_key": "datadome_client_key",
    "moengage_key": "moengage_key",
    "apps_flyer_dev_key": "apps_flyer_dev_key",
    "facebook_app_id": "facebook_app_id",
    "gcm_defaultSenderId": "gcm_defaultSenderId",
    "google_app_id": "google_app_id",
    "obfuscated_client_secret": "obfuscated_client_secret",
    "obfuscated_client_secret_expiring": "obfuscated_client_secret_expiring",
    "crashlytics_mapping_file_id": "com.google.firebase.crashlytics.mapping_file_id",
}

MANIFEST_META = {
    "snap_kit_client_id": "com.snap.kit.clientId",
    "admob_app_id": "com.google.android.gms.ads.APPLICATION_ID",
}

TELEGRAM_FILES = (
    "smali_classes9/com/dicorad/ui/TelegramLinkTextView.smali",
    "res/layout/layout_goplus_banner.xml",
    "res/layout-sw600dp/layout_goplus_banner.xml",
    "res/layout/upsell_consumer_action_bar_title_layout.xml",
)


def read_properties(path: Path):
    result = {}
    for raw in path.read_text(encoding="utf-8-sig").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or line.startswith("!"):
            continue
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        result[key.strip()] = value.strip()
    return result


def usable(value):
    return bool(value) and "REPLACE_" not in value


def load(path: Path, encoding="utf-8"):
    return path.read_text(encoding=encoding, errors="replace")


def save(path: Path, text):
    path.write_text(text, encoding="utf-8", newline="\n")


def apply_strings(tree: Path, cfg: dict):
    path = tree / "res" / "values" / "strings.xml"
    if not path.exists():
        return 0
    text = load(path)
    count = 0

    for cfg_key, xml_name in STRING_KEYS.items():
        value = cfg.get(cfg_key)
        if not usable(value):
            continue
        pattern = re.compile(
            r'(<string\s+name="' + re.escape(xml_name) + r'">)(.*?)(</string>)',
            re.DOTALL,
        )
        replacement = html.escape(value, quote=False)
        new_text, n = pattern.subn(
            lambda m: m.group(1) + replacement + m.group(3), text, count=1
        )
        if n:
            text = new_text
            count += 1

    revision = cfg.get("crashlytics_revision")
    if usable(revision):
        new_text, n = re.subn(
            r'(<string name="com\.google\.firebase\.crashlytics\.version_control_info">.*?revision:\s*\\?")[^"\\]{1,80}(\\?")',
            lambda m: m.group(1) + revision + m.group(2),
            text,
            count=1,
            flags=re.DOTALL,
        )
        if n:
            text = new_text
            count += 1

    save(path, text)
    return count


def apply_manifest(tree: Path, cfg: dict):
    path = tree / "AndroidManifest.xml"
    if not path.exists():
        return 0
    text = load(path)
    count = 0

    for cfg_key, meta_name in MANIFEST_META.items():
        value = cfg.get(cfg_key)
        if not usable(value):
            continue
        pattern = re.compile(
            r'(<meta-data\s+android:name="'
            + re.escape(meta_name)
            + r'"\s+android:value=")([^"]*)(")'
        )
        replacement = html.escape(value, quote=True)
        new_text, n = pattern.subn(
            lambda m: m.group(1) + replacement + m.group(3), text, count=1
        )
        if n:
            text = new_text
            count += 1

    save(path, text)
    return count


def apply_telegram(tree: Path, cfg: dict):
    link = cfg.get("telegram_link")
    if not usable(link):
        return 0
    count = 0
    pattern = re.compile(r"(?:https://)?t\.me/[A-Za-z0-9_]+")
    for rel in TELEGRAM_FILES:
        path = tree / rel
        if not path.exists():
            continue
        text = load(path)
        new_text, n = pattern.subn(lambda _: link, text)
        if n:
            save(path, new_text)
            count += n
    return count


def harden_fileprovider(tree: Path, cfg: dict):
    path = tree / "res" / "xml" / "file_paths.xml"
    if not path.exists() or cfg.get("fileprovider_remove_root_path", "true").lower() != "true":
        return 0
    text = load(path)
    lines = [line for line in text.splitlines() if "<root-path" not in line]
    text = "\n".join(lines) + "\n"
    export_line = '<cache-path name="dicorad_export" path="dicorad_export/" />'
    if export_line not in text and "</paths>" in text:
        text = text.replace("</paths>", "    " + export_line + "\n</paths>")
    save(path, text)
    return 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tree", default="sc_ui_src", help="Рабочее дерево apktool")
    parser.add_argument("--config", default="config.properties", help="Локальный конфиг")
    args = parser.parse_args()

    root = Path(__file__).resolve().parent.parent
    tree = Path(args.tree)
    if not tree.is_absolute():
        tree = root / tree
    config_path = Path(args.config)
    if not config_path.is_absolute():
        config_path = root / config_path

    if not config_path.exists():
        raise SystemExit("Не найден конфиг: " + str(config_path))
    if not tree.is_dir():
        raise SystemExit("Не найдено дерево исходников: " + str(tree))

    cfg = read_properties(config_path)
    total = 0
    total += apply_strings(tree, cfg)
    total += apply_manifest(tree, cfg)
    total += apply_telegram(tree, cfg)
    total += harden_fileprovider(tree, cfg)
    print("apply_config: обновлено значений =", total)


if __name__ == "__main__":
    main()
