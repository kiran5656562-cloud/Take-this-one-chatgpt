# Shadow Chess Assistant

A native Kotlin + Jetpack Compose Android chess assistant featuring a draggable, resizable, minimizable floating chessboard overlay powered by a local offline **Stockfish 19 Lite WASM** engine.

## Features

- **Floating Chessboard Overlay**: Uses Android `WindowManager` (`TYPE_APPLICATION_OVERLAY`) inside a `specialUse` foreground service so you can keep the board open over any app.
  - Drag to move anywhere on screen (both expanded panel and minimized floating icon).
  - Resize via the bottom-right drag handle or `S / M / L` preset buttons.
  - Minimize to a compact floating pill showing the current best move and evaluation, or tap to restore.
- **Local Offline Stockfish 19 Engine**: Bundled directly inside `app/src/main/assets/stockfish/` (`stockfish-19-lite-single.js` + `stockfish-19-lite-single.wasm`) — zero CDN or internet connection needed.
  - Speaks standard UCI (`uci`, `isready`, `ucinewgame`, `position fen`, `go depth`).
  - Displays best move, evaluation (`+0.42`, `M+3`), principal variation (PV), and a best-move arrow directly on the board.
  - One-tap **Play Best** button executes Stockfish's recommended move.
- **Full FIDE Chess Rules**: Tap-to-move and drag-and-drop, legal move indicators, castling, en passant, pawn promotion dialog, check/checkmate/stalemate/draw detection, move history in algebraic notation (SAN), captured pieces, board flip, undo, and reset.

---

## Building & Downloading the APK Using Only an Android Phone (Google AI Studio + GitHub Mobile)

1. **Export from Google AI Studio to GitHub**:
   - In Google AI Studio, open the project menu (top-right **Export / Push to GitHub**) and push this repository to your GitHub account.
2. **Trigger or View the Automatic Build on GitHub Mobile**:
   - Open your repository in the **GitHub** Android app or mobile browser (`github.com/<your-username>/<repo-name>`).
   - Tap the **Actions** tab.
   - The **Build Debug APK** workflow runs automatically on every push (or tap **Build Debug APK -> Run workflow** to trigger it manually).
3. **Download & Install the APK**:
   - Once the workflow run shows a green checkmark, open it and scroll down to **Artifacts**.
   - Tap **`ShadowChessAssistant-debug-apk`** to download the `.zip` file.
   - Open your Android **Files** app, extract `ShadowChessAssistant-debug.apk`, and tap it to install (allow "Install unknown apps" for your Files/browser app if prompted).
4. **Enable Floating Board Permission**:
   - Open **Shadow Chess Assistant**, tap **Grant Overlay Permission**, enable **Allow display over other apps**, and tap **Start Floating Board**.
