package jp.imeworkshop.kotonoha.engine;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import jp.imeworkshop.kotonoha.BuildConfig;

public final class EngineRegistry {
    public enum Choice {
        DIRECT("かな直接入力"),
        DEMO("互換設定"),
        RESEARCH(RegisteredModelEngine.MODEL),
        BENCHMARK_D8("互換設定");

        private final String label;
        Choice(String label) { this.label = label; }

        public boolean available() {
            return switch (this) {
                case DIRECT -> true;
                case DEMO -> false;
                case RESEARCH -> ResearchBackendFactory.available() || BuildConfig.DEBUG;
                case BENCHMARK_D8 -> false;
            };
        }

        public String label() {
            if (this == RESEARCH && !ResearchBackendFactory.available()) return "研究モデル（未接続の検証用）";
            return label;
        }
    }

    public static List<Choice> choices() {
        List<Choice> visible = new ArrayList<>();
        for (Choice choice : Choice.values()) {
            if (choice.available()) visible.add(choice);
        }
        return visible;
    }

    public static Choice defaultChoice() {
        return ResearchBackendFactory.available() ? Choice.RESEARCH : Choice.DIRECT;
    }

    public static ConversionEngine create(Context context, Choice choice) {
        return switch (choice) {
            case DIRECT -> new DirectEngine();
            case DEMO -> new DirectEngine();
            case RESEARCH -> ResearchAdapter.create(context.getApplicationContext());
            case BENCHMARK_D8 -> new DirectEngine();
        };
    }

    private EngineRegistry() {}
}
