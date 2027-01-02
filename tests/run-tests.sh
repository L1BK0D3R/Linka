#!/usr/bin/env bash
# Pure-JVM regression tests (main()-based, no framework). Each test
# compiles with the pure logic sources and runs; any failure exits 1.
set -euo pipefail
cd "$(dirname "$0")/.."
KOTLINC="${KOTLINC:-kotlinc}"
PURE="app/src/main/java/com/han/linka/ThemeColors.kt app/src/main/java/com/han/linka/FloatingLogic.kt app/src/main/java/com/han/linka/PanelMetrics.kt app/src/main/java/com/han/linka/PastePhotoLogic.kt app/src/main/java/com/han/linka/TypingTokenLogic.kt app/src/main/java/com/han/linka/PcToggleLogic.kt app/src/main/java/com/han/linka/VoiceLifecycle.kt app/src/main/java/com/han/linka/LanguageDetection.kt app/src/main/java/com/han/linka/WordIndex.kt app/src/main/java/com/han/linka/Dictionary.kt app/src/main/java/com/han/linka/MyDictionary.kt app/src/main/java/com/han/linka/NavInsetLogic.kt app/src/main/java/com/han/linka/KeyboardCustomizerLogic.kt app/src/main/java/com/han/linka/SmartSuggestionLogic.kt app/src/main/java/com/han/linka/MyanmarEInputLogic.kt app/src/main/java/com/han/linka/BottomRowLogic.kt app/src/main/java/com/han/linka/KeyDoubleTapLogic.kt app/src/main/java/com/han/linka/KeyboardVisualMetrics.kt app/src/main/java/com/han/linka/TranslationLogic.kt app/src/main/java/com/han/linka/Languages.kt app/src/main/java/com/han/linka/NotepadLogic.kt app/src/main/java/com/han/linka/EmojiData.kt app/src/main/java/com/han/linka/BackupLogic.kt app/src/main/java/com/han/linka/CaptureCursorLogic.kt app/src/main/java/com/han/linka/BackPreserveLogic.kt app/src/main/java/com/han/linka/GifMasonryLogic.kt app/src/main/java/com/han/linka/GifPaginationLogic.kt app/src/main/java/com/han/linka/SearchChips.kt app/src/main/java/com/han/linka/PersonalDictionaryLogic.kt app/src/main/java/com/han/linka/AutocorrectLogic.kt app/src/main/java/com/han/linka/CurrencyLogic.kt app/src/main/java/com/han/linka/SettingsL10n.kt app/src/main/java/com/han/linka/SetupGateLogic.kt app/src/main/java/com/han/linka/UpdateDownloadLogic.kt app/src/main/java/com/han/linka/KeyLabelLogic.kt app/src/main/java/com/han/linka/DictionaryLogic.kt app/src/main/java/com/han/linka/SnippetLogic.kt app/src/main/java/com/han/linka/CalculatorLogic.kt app/src/main/java/com/han/linka/SelectionActionsLogic.kt app/src/main/java/com/han/linka/ToolbarArrangeLogic.kt app/src/main/java/com/han/linka/ToolRegistry.kt app/src/main/java/com/han/linka/KeyboardUiState.kt app/src/main/java/com/han/linka/RecentToolsLogic.kt app/src/main/java/com/han/linka/ToolbarStripLogic.kt app/src/main/java/com/han/linka/NGramLogic.kt app/src/main/java/com/han/linka/OtpLogic.kt app/src/main/java/com/han/linka/UndoRedoLogic.kt app/src/main/java/com/han/linka/KeySoundLogic.kt app/src/main/java/com/han/linka/QuickPasteLogic.kt app/src/main/java/com/han/linka/PanelHeightLogic.kt app/src/main/java/com/han/linka/LearnedEmojiLogic.kt app/src/main/java/com/han/linka/EmailLearnLogic.kt app/src/main/java/com/han/linka/UnitConverterLogic.kt app/src/main/java/com/han/linka/ClipboardSearchLogic.kt app/src/main/java/com/han/linka/EmojiMixLogic.kt"
mkdir -p /tmp/linka-tests
for t in tests/*Test.kt; do
  grep -q "fun main" "$t" || { echo "skip $t (no main)"; continue; }
  name=$(basename "$t" .kt)
  echo "== $name"
  # shellcheck disable=SC2086
  "$KOTLINC" $PURE "$t" -include-runtime -d "/tmp/linka-tests/$name.jar"
  java -jar "/tmp/linka-tests/$name.jar"
done
echo "ALL TESTS PASS"
