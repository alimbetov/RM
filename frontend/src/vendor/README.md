# Vendored QR encoder

Upstream: https://github.com/kazuhikoarase/qrcode-generator
Pinned commit: 83b7e8fe3fddd3b0368dbafd6ce56995bd25e3c8
Original path: js/dist/qrcode.mjs
Git blob: 444522524987df3a4e37c2a5150dc5c8a052bd44
License: MIT (LICENSE-qrcode-generator.txt, original blob 150770c0fc2994865ccdbef6662735cc083e780d).

The module is byte-for-byte upstream. RM uses its matrix API only; no upstream HTML generation, no remote QR service, no external network call, no runtime npm dependency. The adjacent .d.mts is an RM-authored narrow declaration. The printable wrapper is qualification-only; the URL must be loopback HTTPS with the existing canonical app path. No production release authorization. The golden matrix test uses independently generated Python qrcode byte-mode/ECC-M masks 0..7.
