# Third-Party Licenses

Shadow Chess Assistant bundles the following open-source chess engine locally inside `app/src/main/assets/stockfish/` so it runs 100% offline with zero external CDN requests:

- **Stockfish 19 Lite WASM (`stockfish.js`)**
  - Upstream engine: Official Stockfish chess engine (https://github.com/official-stockfish/Stockfish)
  - WebAssembly distribution: `nmrugg/stockfish.js` v19.0.1 (`stockfish-19-lite-single.js` and `stockfish-19-lite-single.wasm`) (https://github.com/nmrugg/stockfish.js)
  - License: **GNU General Public License v3.0 (GPL-3.0)**
  - Full license text bundled inside the APK at `app/src/main/assets/stockfish/Copying.txt`.
