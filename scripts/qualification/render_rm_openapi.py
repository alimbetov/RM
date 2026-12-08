#!/usr/bin/env python3
"""Render deployment copies of reviewed RM OpenAPI contracts."""
import argparse
import json
import os
import re
from pathlib import Path

LABEL = r"[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?"
HOST = re.compile(LABEL + r"(?:\." + LABEL + r")*")
PREFIX = re.compile(r"(?:/[A-Za-z0-9_-]+)*")


def public_base(env):
    scheme = env.get("RM_URL_SCHEME", "http")
    host = env.get("RM_HOSTNAME", "localhost")
    port_text = env.get("RM_URL_PORT", env.get("SERVER_PORT", "8080"))
    prefix = env.get("RM_CONTEXT_PATH", "")
    if scheme not in ("http", "https"):
        raise ValueError("Invalid RM scheme")
    if len(host) > 253 or HOST.fullmatch(host) is None:
        raise ValueError("Invalid RM hostname")
    host = host.lower()
    if re.fullmatch(r"[0-9]+", port_text) is None or not 1 <= int(port_text) <= 65535:
        raise ValueError("Invalid RM port")
    if PREFIX.fullmatch(prefix) is None:
        raise ValueError("Invalid RM context path")
    strict = env.get("RM_URL_STRICT_DEPLOYMENT", "false").lower() == "true"
    profiles = {p.strip() for p in env.get("SPRING_PROFILES_ACTIVE", "").split(",")}
    if strict or profiles.intersection({"prod", "production"}):
        lower = host.lower()
        if (scheme != "https" or "." not in lower or lower.endswith(".localhost")
                or re.fullmatch(r"[0-9.]+", lower)):
            raise ValueError("RM deployment requires HTTPS and a configured DNS hostname")
    port = int(port_text)
    authority = host if (scheme, port) in (("https", 443), ("http", 80)) else f"{host}:{port}"
    origin = f"{scheme}://{authority}"
    native = env.get("RM_SECURITY_NATIVE_QUALIFICATION_ENABLED", "false").lower() == "true"
    legacy = env.get("RM_SECURITY_NATIVE_ORIGIN", "")
    if native and scheme != "https":
        raise ValueError("Native HTTP requires canonical HTTPS origin")
    if native and legacy.strip() and legacy != origin:
        raise ValueError("RM native origin must match canonical deployment origin")
    return origin + prefix


def render(source, output, env):
    source = Path(source).resolve(strict=True)
    output = Path(output).resolve()
    if output == source or source in output.parents or output in source.parents:
        raise ValueError("Output must be separate from reviewed source contracts")
    if output.exists():
        raise ValueError("Output directory must not already exist")
    base = public_base(env)
    documents = {}
    for file in sorted(source.glob("*.openapi.json")):
        data = json.loads(file.read_text(encoding="utf-8"))
        if not isinstance(data, dict) or not str(data.get("openapi", "")).startswith("3."):
            raise ValueError(f"Invalid OpenAPI contract: {file.name}")
        paths = data.get("paths")
        if not isinstance(paths, dict) or not paths or any(
                not route.startswith("/api/v1/") for route in paths):
            raise ValueError(f"Unexpected RM paths: {file.name}")
        for item in paths.values():
            if not isinstance(item, dict) or "servers" in item:
                raise ValueError(f"Unsupported path server override: {file.name}")
            for verb in ("get", "post", "put", "delete", "patch", "head", "options", "trace"):
                if isinstance(item.get(verb), dict) and "servers" in item[verb]:
                    raise ValueError(f"Unsupported operation server override: {file.name}")
        data["servers"] = [{"url": base}]
        documents[file.name] = data
    if not documents:
        raise ValueError("No reviewed RM OpenAPI contracts found")
    output.mkdir(parents=True, exist_ok=False)
    for name, document in documents.items():
        (output / name).write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n",
                                   encoding="utf-8")
    return len(documents)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", default="docs/api")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    count = render(args.source, args.output, os.environ)
    print(f"Rendered {count} deployment contracts")


if __name__ == "__main__":
    main()
