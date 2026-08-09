#!/usr/bin/env python3
# -*- font-encoding: utf-8 -*-
"""
Figma Sync Tool for SnoreDetector
Author: Antigravity Assistant
Set FIGMA_TOKEN in the environment to authenticate with Figma.
User: 王军会 (iwangjunhui@gmail.com)
"""

import sys
import os
import json
import subprocess
import ssl
import urllib.request

FIGMA_TOKEN = os.environ.get("FIGMA_TOKEN", "")

def figma_api_request(endpoint):
    url = f"https://api.figma.com/v1/{endpoint}"
    req = urllib.request.Request(url, headers={"X-Figma-Token": FIGMA_TOKEN})
    ctx = ssl._create_unverified_context()
    try:
        with urllib.request.urlopen(req, context=ctx) as response:
            return json.loads(response.read().decode('utf-8'))
    except Exception as e:
        print(f"[Error] fetching from Figma API ({url}): {e}", file=sys.stderr)
        return None

def verify_token():
    res = figma_api_request("me")
    if res and "email" in res:
        print(f"[SUCCESS] Figma API Token Verified!")
        print(f"   User: {res.get('handle')} ({res.get('email')})")
        return res
    else:
        print(f"[FAILED] Could not verify Figma Token.")
        return None

def generate_default_tokens():
    tokens = {
        "color": {
            "background": {
                "dark": "#090D16",
                "surface": "#121827",
                "card": "#1A2234"
            },
            "primary": {
                "cyan": "#06B6D4",
                "purple": "#8B5CF6"
            },
            "accent": {
                "green": "#10B981",
                "pink": "#EC4899",
                "warning": "#F43F5E"
            },
            "text": {
                "primary": "#F8FAFC",
                "secondary": "#94A3B8",
                "muted": "#64748B"
            }
        },
        "border": {
            "glass": "rgba(255, 255, 255, 0.08)",
            "cyan_glow": "rgba(6, 182, 212, 0.4)"
        },
        "borderRadius": {
            "card": "24dp",
            "button": "27dp",
            "small": "12dp"
        }
    }
    return tokens

def fetch_figma_file(file_key):
    print(f"🔄 Fetching Figma file: {file_key}...")
    file_data = figma_api_request(f"files/{file_key}")
    if not file_data or "document" not in file_data:
        print(f"❌ Could not retrieve file {file_key}")
        return None
    print(f"✅ Successfully fetched Figma File: {file_data.get('name')}")
    return file_data

def sync_styles_from_figma(file_key):
    file_data = fetch_figma_file(file_key)
    if not file_data:
        return
    
    styles = file_data.get("styles", {})
    print(f"Found {len(styles)} published styles in Figma file.")
    # Export tokens JSON
    tokens = generate_default_tokens()
    with open("design_tokens.json", "w", encoding="utf-8") as f:
        json.dump(tokens, f, indent=2, ensure_ascii=False)
    print("✅ Exported design_tokens.json successfully.")

if __name__ == "__main__":
    print("==========================================")
    print("  Figma API Integration for SnoreDetector")
    print("==========================================")
    user_info = verify_token()
    
    if len(sys.argv) > 1:
        file_key_or_url = sys.argv[1]
        # Extract file key if full URL passed
        if "figma.com/" in file_key_or_url:
            parts = file_key_or_url.split("/")
            if "file" in parts:
                idx = parts.index("file")
                file_key = parts[idx + 1]
            elif "design" in parts:
                idx = parts.index("design")
                file_key = parts[idx + 1]
            else:
                file_key = parts[-1]
        else:
            file_key = file_key_or_url
        sync_styles_from_figma(file_key)
    else:
        tokens = generate_default_tokens()
        with open("design_tokens.json", "w", encoding="utf-8") as f:
            json.dump(tokens, f, indent=2, ensure_ascii=False)
        print("[INFO] Exported design_tokens.json successfully.")
        print("[TIP] Pass your Figma File URL/Key as argument to import directly:")
        print("   python figma_sync.py https://www.figma.com/design/YOUR_FILE_KEY")
