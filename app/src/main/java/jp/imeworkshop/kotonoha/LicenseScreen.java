package jp.imeworkshop.kotonoha;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Offline index plus original notices, adapted from Sumire OpenSourceLicenses. MIT, Kazuma Naka. */
final class LicenseScreen {
    record Entry(String title, String asset) {}

    /**
     * Application, policy, and third-party runtime/library notices bundled in assets/licenses/.
     */
    private static final List<Entry> APP_AND_THIRD_PARTY_ENTRIES = List.of(
            new Entry("ことのは入力の出典・構成", "licenses/sources.txt"),
            new Entry("ことのは入力について", "licenses/release/README.md"),
            new Entry("自作部分 — Apache 2.0", "licenses/release/LICENSE"),
            new Entry("ライセンスの適用範囲", "licenses/release/LICENSE_SCOPE.md"),
            new Entry("第三者通知", "licenses/release/THIRD_PARTY_NOTICES"),
            new Entry("同梱資材の条件", "licenses/component-scope.txt"),
            new Entry("資材別の条件・帰属", "licenses/asset-scope.txt"),
            new Entry("成分別ライセンス一覧（TSV）", "licenses/release/COMPONENT_LICENSE_MAP.tsv"),
            new Entry("MPL-2.0対応ソースの入手方法（Eigen・certifi）", "licenses/release/SOURCE-FORM.txt"),
            new Entry("Mozilla Public License 2.0 全文", "licenses/runtime-313/MPL-2.0.txt"),
            new Entry("certifi 2026.10.23（CA証明書束・MPL-2.0）", "licenses/runtime-313/certifi-2026.10.23-LICENSE.txt"),
            new Entry("bootstrap.imy 入れ子依存ライブラリ通知（10成分）", "licenses/runtime-313/bootstrap-vendored-notices.txt"),
            new Entry("共有ライセンス通知（pyelftools・setuptools・libc++）", "licenses/shared-notices.txt"),
            new Entry("NumPy内蔵C/C++成分通知（Dragon4・PocketFFT）", "licenses/native-supplement.txt"),
            new Entry("プライバシーポリシー", "licenses/release/PRIVACY_POLICY.md"),
            new Entry("既知の制約", "licenses/release/KNOWN_LIMITATIONS.md"),
            new Entry("Sumire — MIT", "licenses/sumire-mit.txt"),
            new Entry("Mozc派生辞書の通知", "licenses/d8/DICTIONARY-NOTICES.txt"),
            new Entry("Mozcライセンス全文", "licenses/d8/MOZC-LICENSE"),
            new Entry("ONNX Runtime — MIT", "licenses/d8/ONNXRUNTIME-LICENSE.txt"),
            new Entry("ONNX Runtime 第三者通知", "licenses/d8/ONNXRUNTIME-THIRDPARTY.txt"),
            new Entry("AndroidX Autofillと依存関係", "licenses/androidx-notice.txt"),
            new Entry("AndroidX — Apache 2.0", "licenses/androidx-apache-2.txt"),
            new Entry("MASSIVE補完表の出典・改変記録", "licenses/prediction-provenance.txt"),
            new Entry("CC BY 4.0 ライセンス全文", "licenses/cc-by-4.txt"),
            new Entry("Amazon MASSIVE 1.1 LICENSE（CC BY 4.0）", "licenses/MASSIVE-1.1-LICENSE.txt"),
            new Entry("Amazon MASSIVE 1.1 NOTICE（SLURP帰属）", "licenses/MASSIVE-1.1-NOTICE.md"),
            new Entry("UniDic 2.1.2 ライセンス（構築時使用・BSD-3-Clause）", "licenses/unidic-2.1.2-LICENSE.txt"),
            new Entry("unidic-lite 1.0.8 ラッパーライセンス（構築時使用・MIT）", "licenses/unidic-lite-1.0.8-LICENSE.txt"),
            new Entry("Chaquopy-LICENSE.txt", "licenses/runtime-313/Chaquopy-LICENSE.txt"),
            new Entry("chaquopy_libcxx-180000.dist-info_LICENSE.TXT", "licenses/runtime-313/chaquopy_libcxx-180000.dist-info_LICENSE.TXT"),
            new Entry("chaquopy_openblas-0.3.33.dist-info_LICENSE", "licenses/runtime-313/chaquopy_openblas-0.3.33.dist-info_LICENSE"),
            new Entry("CPython-Android-build-env.sh", "licenses/runtime-313/CPython-Android-build-env.sh"),
            new Entry("CPython-Android-build.py", "licenses/runtime-313/CPython-Android-build.py"),
            new Entry("CPython-Expat-COPYING.txt", "licenses/runtime-313/CPython-Expat-COPYING.txt"),
            new Entry("CPython-libmpdec-notice.h", "licenses/runtime-313/CPython-libmpdec-notice.h"),
            new Entry("CPython-LICENSE.txt", "licenses/runtime-313/CPython-LICENSE.txt"),
            new Entry("CPython 3.13.16 下位実装のライセンス（MT19937・HACL*）", "licenses/runtime-313/CPython-additional-notices.txt"),
            new Entry("NumPy 1.26.2 ma ライセンス（masked arrays）", "licenses/runtime-313/NumPy-ma-LICENSE.txt"),
            new Entry("NumPy 1.26.2 random ライセンス（6系統）", "licenses/runtime-313/NumPy-random-additional-notices.txt"),
            new Entry("PocketFFT sin/cos近似の帰属表示", "licenses/runtime-313/PocketFFT-sincospi-attribution.txt"),
            new Entry("libffi-3.4.4-LICENSE.txt", "licenses/runtime-313/libffi-3.4.4-LICENSE.txt"),
            new Entry("marisa_trie-1.3.1.dist-info_licenses_LICENSE", "licenses/runtime-313/marisa_trie-1.3.1.dist-info_licenses_LICENSE"),
            new Entry("marisa_trie-1.3.1.dist-info_licenses_marisa-trie_COPYING.md", "licenses/runtime-313/marisa_trie-1.3.1.dist-info_licenses_marisa-trie_COPYING.md"),
            new Entry("marisa_trie-1.3.1.dist-info_licenses_NDK-NOTICE", "licenses/runtime-313/marisa_trie-1.3.1.dist-info_licenses_NDK-NOTICE"),
            new Entry("numpy-1.26.2.dist-info_LICENSE.txt", "licenses/runtime-313/numpy-1.26.2.dist-info_LICENSE.txt"),
            new Entry("numpy-1.26.2.dist-info_LICENSES_bundled.txt", "licenses/runtime-313/numpy-1.26.2.dist-info_LICENSES_bundled.txt"),
            new Entry("numpy_core_include_numpy_libdivide_LICENSE.txt", "licenses/runtime-313/numpy_core_include_numpy_libdivide_LICENSE.txt"),
            new Entry("numpy_LICENSE.txt", "licenses/runtime-313/numpy_LICENSE.txt"),
            new Entry("OpenBLAS-LICENSE.txt", "licenses/runtime-313/OpenBLAS-LICENSE.txt"),
            new Entry("OpenBLAS-Netlib-LICENSE.txt", "licenses/runtime-313/OpenBLAS-Netlib-LICENSE.txt"),
            new Entry("OpenSSL-3.5.9-LICENSE.txt", "licenses/runtime-313/OpenSSL-3.5.9-LICENSE.txt"),
            new Entry("ランタイム対応ソース一覧（SOURCES.txt）", "licenses/runtime-313/SOURCES.txt")
    );

    /**
     * Model description and data attribution bundled for offline access.
     */
    private static final List<Entry> MODEL_PROVENANCE_ENTRIES = List.of(
            new Entry("モデルカード", "licenses/release/MODEL_CARD.md"),
            new Entry("データ帰属表示（DATA_ATTRIBUTION）", "licenses/release/DATA_ATTRIBUTION.txt")
    );

    static List<Entry> allEntries() {
        List<Entry> combined = new ArrayList<>(APP_AND_THIRD_PARTY_ENTRIES.size() + MODEL_PROVENANCE_ENTRIES.size());
        combined.addAll(APP_AND_THIRD_PARTY_ENTRIES);
        combined.addAll(MODEL_PROVENANCE_ENTRIES);
        return Collections.unmodifiableList(combined);
    }

    static void show(Activity activity) {
        List<Entry> entries = allEntries();
        String[] titles = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) titles[i] = entries.get(i).title();
        new AlertDialog.Builder(activity).setTitle("ライセンスと出典")
                .setItems(titles,
                        (dialog, position) -> showNotice(activity, entries.get(position).title(), entries.get(position).asset()))
                .setNegativeButton("閉じる", null).show();
    }


    // Display-only TSV parsing. Source assets and all non-TSV notice text are unchanged.
    static List<List<String>> parseTsv(String input) {
        String source = input.startsWith("\uFEFF") ? input.substring(1) : input;
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false, fieldStart = true, rowHasContent = false;
        for (int i = 0; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < source.length() && source.charAt(i + 1) == '"') {
                        field.append('"'); i++;
                    } else quoted = false;
                } else field.append(ch);
                continue;
            }
            if (ch == '"' && fieldStart) {
                quoted = true; fieldStart = false; rowHasContent = true;
            } else if (ch == '\t') {
                row.add(field.toString()); field.setLength(0);
                fieldStart = true; rowHasContent = true;
            } else if (ch == '\r' || ch == '\n') {
                if (rowHasContent || !row.isEmpty() || field.length() > 0) row.add(field.toString());
                rows.add(row); row = new ArrayList<>(); field.setLength(0);
                fieldStart = true; rowHasContent = false;
                if (ch == '\r' && i + 1 < source.length() && source.charAt(i + 1) == '\n') i++;
            } else {
                field.append(ch); fieldStart = false; rowHasContent = true;
            }
        }
        if (quoted) return null; // Malformed input is shown verbatim, never silently truncated.
        if (rowHasContent || !row.isEmpty() || field.length() > 0) {
            row.add(field.toString()); rows.add(row);
        }
        return rows;
    }

    private static String columnLabel(String header, int index) {
        if (header.isEmpty()) return "Column " + (index + 1) + " [空の見出し / empty header]";
        String name = switch (header) {
            case "component_id" -> "Component ID";
            case "component" -> "Component";
            case "version" -> "Version";
            case "license_scope" -> "License";
            case "notice_route" -> "Notice";
            case "scope" -> "Scope";
            default -> header;
        };
        return name.equals(header) ? header : name + " [" + header + "]";
    }

    static String formatNotice(String asset, String raw) {
        if (!asset.toLowerCase(java.util.Locale.ROOT).endsWith(".tsv")) return raw;
        List<List<String>> rows = parseTsv(raw);
        if (rows == null || rows.isEmpty() || rows.get(0).isEmpty()) return raw;
        List<String> headers = rows.get(0);
        int idColumn = headers.indexOf("component_id");
        StringBuilder out = new StringBuilder("列 / Columns:\n");
        for (int col = 0; col < headers.size(); col++)
            out.append(col + 1).append(". ").append(columnLabel(headers.get(col), col)).append('\n');
        for (int r = 1; r < rows.size(); r++) {
            List<String> values = rows.get(r);
            String title = idColumn >= 0 && idColumn < values.size() ? values.get(idColumn) : "";
            out.append("\n────────\n【").append(title.isEmpty() ? "行 / Row " + r : title).append("】\n\n");
            int columns = Math.max(headers.size(), values.size());
            for (int col = 0; col < columns; col++) {
                String label = col < headers.size() ? columnLabel(headers.get(col), col) : "Column " + (col + 1) + " [見出しなし / no header]";
                String value = col >= values.size() ? "（列なし / missing）" : values.get(col).isEmpty() ? "（空欄 / empty）" : values.get(col);
                out.append(label).append(": ").append(value).append("\n\n");
            }
        }
        return out.toString();
    }

    private static void showNotice(Activity activity, String title, String asset) {
        ScrollView panel = new ScrollView(activity);
        TextView text = new TextView(activity);
        int padding = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        text.setPadding(padding, padding, padding, padding);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        try (InputStream in = activity.getAssets().open(asset)) {
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int length;
            while ((length = in.read(buffer)) != -1) result.write(buffer, 0, length);
            String raw = new String(result.toByteArray(), StandardCharsets.UTF_8);
            if (asset.toLowerCase(java.util.Locale.ROOT).endsWith(".tsv")) {
                text.setTypeface(Typeface.DEFAULT);
                text.setHorizontallyScrolling(false);
            }
            text.setText(formatNotice(asset, raw));
        } catch (IOException ignored) {
            text.setText("通知ファイルを読み込めません。");
        }
        panel.addView(text);
        new AlertDialog.Builder(activity).setTitle(title).setView(panel).setPositiveButton("閉じる", null).show();
    }

    private LicenseScreen() {}
}
