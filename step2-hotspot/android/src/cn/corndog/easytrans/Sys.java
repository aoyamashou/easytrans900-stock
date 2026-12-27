package cn.corndog.easytrans;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

// sysfs / proc 读取，以及一个常驻的 root shell
final class Sys {
    private Sys() {}

    static String read(String path) {
        File f = new File(path);
        if (!f.canRead()) return null;
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n, total = 0;
            StringBuilder sb = new StringBuilder();
            while ((n = in.read(buf)) > 0 && total < 1 << 20) {
                sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                total += n;
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    static String readTrim(String path) {
        String s = read(path);
        return s == null ? null : s.trim();
    }

    static Long readLong(String path) {
        String s = readTrim(path);
        if (s == null || s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /* ---------- root shell ---------- */

    private static Process shell;
    private static OutputStream shellIn;
    private static BufferedReader shellOut;
    private static final String END = "__ET_END__";

    // 以 root 运行一条命令，返回 stdout（含 stderr）；失败返回 null
    static synchronized String su(String cmd) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (shell == null) {
                    shell = new ProcessBuilder("su").redirectErrorStream(true).start();
                    shellIn = shell.getOutputStream();
                    shellOut = new BufferedReader(new InputStreamReader(shell.getInputStream(), StandardCharsets.UTF_8));
                }
                shellIn.write(("(" + cmd + ") 2>&1 </dev/null; echo " + END + "$?\n").getBytes(StandardCharsets.UTF_8));
                shellIn.flush();
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = shellOut.readLine()) != null) {
                    int i = line.indexOf(END);
                    if (i >= 0) {
                        sb.append(line, 0, i);
                        lastExit = parseInt(line.substring(i + END.length()), -1);
                        return sb.toString();
                    }
                    sb.append(line).append('\n');
                }
                throw new IllegalStateException("su closed");
            } catch (Exception e) {
                if (shell != null) shell.destroy();
                shell = null;
            }
        }
        lastExit = -1;
        return null;
    }

    static int lastExit;

    static boolean suOk(String cmd) {
        return su(cmd) != null && lastExit == 0;
    }

    static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
