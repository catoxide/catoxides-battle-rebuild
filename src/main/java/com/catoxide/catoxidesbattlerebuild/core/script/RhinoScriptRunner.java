package com.catoxide.catoxidesbattlerebuild.core.script;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.ContextFactory;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptableObject;
import dev.latvian.mods.rhino.Undefined;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 真正碰 Rhino 的类 —— 只在 {@link ContentPackScripting#available()} 为 true 时被加载，
 * 所以 Rhino 缺席时本类不会被解析（不会 NoClassDefFoundError）。
 *
 * <p>沙箱：{@code initSafeStandardObjects()}（没有 Packages / Java / 反射），
 * 脚本只能看见 {@code recipes}（{@link ScriptApi}）和 {@code log}（{@link LogFunction}）。
 */
final class RhinoScriptRunner {

    private RhinoScriptRunner() {
    }

    static boolean run(String packId, File jar) {
        List<ScriptEntry> scripts = readScripts(jar);
        if (scripts.isEmpty()) {
            return false;
        }

        ContextFactory factory = new ContextFactory();
        Context cx = factory.enter();
        ScriptableObject scope = cx.initSafeStandardObjects();

        ScriptApi api = new ScriptApi(packId);
        ScriptableObject.putProperty(scope, "recipes", cx.javaToJS(api, scope), cx);
        ScriptableObject.putProperty(scope, "log", new LogFunction(packId), cx);

        for (ScriptEntry script : scripts) {
            try {
                cx.evaluateString(scope, script.source(),
                        "contentpack/" + packId + "/" + script.name(), 1, null);
            } catch (Throwable t) {
                LogManager.serverError("PackScript",
                        "Pack '%s': script '%s' failed: %s", packId, script.name(), t);
                throw new IllegalStateException(
                        "pack '" + packId + "' script '" + script.name() + "' failed: " + t, t);
            }
        }
        return true;
    }

    private static List<ScriptEntry> readScripts(File jar) {
        if (jar == null || !jar.isFile()) {
            return List.of();
        }
        List<ScriptEntry> scripts = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("scripts/") || !name.endsWith(".js")) {
                    continue;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    scripts.add(new ScriptEntry(name, new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read scripts from '" + jar + "': " + e.getMessage(), e);
        }
        scripts.sort(Comparator.comparing(ScriptEntry::name));
        return scripts;
    }

    private record ScriptEntry(String name, String source) {
    }

    /** 全局 {@code log(...)}：拼接参数后交给 LogManager。 */
    private static final class LogFunction extends BaseFunction {

        private final String packId;

        private LogFunction(String packId) {
            this.packId = packId;
        }

        @Override
        public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
            StringBuilder message = new StringBuilder();
            for (int i = 0; i < args.length; i++) {
                if (i > 0) {
                    message.append(' ');
                }
                message.append(args[i]);
            }
            LogManager.serverInfo("PackScript/" + packId, "%s", message);
            return Undefined.INSTANCE;
        }
    }
}
