package cn.onepersonlab.opl.phasezero;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.system.Os;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class Probe extends Instrumentation {
    private static final String GUEST_BIN = "/usr/bin";
    private static final String GUEST_NODE = GUEST_BIN + "/node";
    private static final String NODE_PRELOAD =
        "/system/bin/libc++_shared.so:/system/bin/libz.so:/system/bin/libcrypto.so:"
        + "/system/bin/libssl.so:/system/bin/libicudata.so:/system/bin/libicuuc.so:/system/bin/libicui18n.so";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context context = getTargetContext();
            File lib = new File(context.getApplicationInfo().nativeLibraryDir);
            String node = new File(lib, "libnodecli.so").getAbsolutePath();
            result.putInt("uid", android.os.Process.myUid());
            result.putInt("targetSdk", context.getApplicationInfo().targetSdkVersion);
            result.putString("abi", android.os.Build.SUPPORTED_ABIS[0]);
            try (BufferedReader label = new BufferedReader(new FileReader("/proc/self/attr/current"))) {
                result.putString("selinux_domain", label.readLine().split(":")[2]);
            }

            File cert = new File(context.getFilesDir(), "rootfs/etc/ssl/cert.pem");
            cert.getParentFile().mkdirs();
            try (java.io.InputStream input = context.getAssets().open("tls/cert.pem");
                 FileOutputStream output = new FileOutputStream(cert)) {
                input.transferTo(output);
            }
            run(context, result, "node_version", lib, node, "--version");
            String https = "fetch('https://gateway.medopl.com/api/v1/auth/login',{redirect:'error'})"
                + ".then(r=>console.log('HTTP '+r.status))"
                + ".catch(e=>{console.error(e.cause?.code||e.message);process.exit(2)})";
            run(context, result, "node_https", lib, node, "-e", https);

            File root = new File(context.getFilesDir(), "rootfs");
            File nodeCommand = new File(root, GUEST_NODE);
            if (!nodeCommand.getParentFile().isDirectory() && !nodeCommand.getParentFile().mkdirs())
                throw new IOException("Failed to create guest Node command directory");
            File opt = new File(root,"opt/node");
            if (!opt.isDirectory() && !opt.mkdirs()) throw new IOException("Failed to create Node library directory");
            copyNative(lib,opt);
            copyAssetLibraries(context, opt);
            Os.chmod(new File(opt,"libnodecli.so").getAbsolutePath(), 0755);
            copyFile(new File(lib, "libnodecli.so"), nodeCommand);
            Os.chmod(nodeCommand.getAbsolutePath(), 0755);
            run(context, result, "proot_version", lib,
                new File(lib, "libproot.so").getAbsolutePath(), "--version");
            runGuest(context, result, "node_guest", root, lib, GUEST_NODE, "--version");
            runGuest(context, result, "node_guest_https", root, lib, GUEST_NODE, "-e", https);
            finish(Activity.RESULT_OK, result);
        } catch (Exception error) {
            result.putString("fixture_error", error.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static void runGuest(Context context, Bundle result, String name, File root,
                                 File libraryDirectory, String... guestArguments) throws Exception {
        File temporaryDirectory = new File(context.getFilesDir(), "proot-tmp");
        if (!temporaryDirectory.isDirectory() && !temporaryDirectory.mkdirs())
            throw new IOException("Failed to create PRoot temporary directory");
        File guestLibraries = new File(root, "usr/lib");
        if (!guestLibraries.isDirectory() && !guestLibraries.mkdirs())
            throw new IOException("Failed to create guest library directory");
        for (String mountPoint : new String[] {
                "system", "apex", "vendor", "data", "dev", "proc", "tmp", "linkerconfig"}) {
            File directory = new File(root, mountPoint);
            if (!directory.isDirectory() && !directory.mkdirs())
                throw new IOException("Failed to create guest mount point " + mountPoint);
        }
        File linkerConfig = new File(root, "linkerconfig/ld.config.txt");
        if (!linkerConfig.isFile() && !linkerConfig.createNewFile())
            throw new IOException("Failed to create guest linker configuration mount point");
        ArrayList<String> command = new ArrayList<>(Arrays.asList(
            new File(libraryDirectory, "libproot.so").getAbsolutePath(),
            "-r", root.getAbsolutePath(), "-b", "/system:/system", "-b", "/vendor:/vendor",
            "-b", "/data:/data", "-b", "/apex:/apex",
            "-b", "/linkerconfig/ld.config.txt:/linkerconfig/ld.config.txt",
            "-b", "/dev:/dev", "-b", "/proc:/proc",
            "-b", libraryDirectory.getAbsolutePath() + ":/usr/lib",
            "-b", temporaryDirectory.getAbsolutePath()+":/tmp", "-w", "/"));
        command.addAll(Arrays.asList(guestArguments));
        Map<String, String> environment = new HashMap<>();
        environment.put("PROOT_TMP_DIR", temporaryDirectory.getAbsolutePath());
        environment.put("PROOT_LOADER",
            new File(libraryDirectory, "libloader.so").getAbsolutePath());
        environment.put("LD_LIBRARY_PATH", libraryDirectory.getAbsolutePath()
            + ":/system/bin:/opt/node:/usr/lib");
        runWithEnvironment(context, result, name, libraryDirectory, environment,
            command.toArray(new String[0]));
    }

    private static void copyNative(File from, File to) throws IOException {
        File[] libraries = from.listFiles();
        if (libraries == null) throw new IOException("Failed to list APK native libraries");
        byte[] bytes = new byte[65536];
        for (File library : libraries) {
            if (!library.isFile() || !library.getName().startsWith("lib")
                    || !library.getName().contains(".so")) continue;
            try (FileInputStream input = new FileInputStream(library);
                 FileOutputStream output = new FileOutputStream(new File(to, library.getName()))) {
                int count;
                while ((count=input.read(bytes)) >= 0) output.write(bytes,0,count);
            }
        }
    }

    private static void copyFile(File from, File to) throws IOException {
        byte[] bytes = new byte[65536];
        try (FileInputStream input = new FileInputStream(from);
             FileOutputStream output = new FileOutputStream(to)) {
            int count;
            while ((count = input.read(bytes)) >= 0) output.write(bytes, 0, count);
        }
    }

    private static void copyAssetLibraries(Context context, File directory) throws IOException {
        String[] names = context.getAssets().list("node");
        if (names == null) throw new IOException("Failed to list Node runtime libraries");
        for (String name : names) {
            try (java.io.InputStream input = context.getAssets().open("node/" + name);
                 FileOutputStream output = new FileOutputStream(new File(directory, name))) {
                byte[] bytes = new byte[65536];
                int count;
                while ((count = input.read(bytes)) >= 0) output.write(bytes, 0, count);
            }
        }
    }

    private static void run(Context context, Bundle result, String name, File libraryDirectory,
                            String... arguments) throws Exception {
        runWithEnvironment(context, result, name, libraryDirectory,
            new HashMap<String, String>(), arguments);
    }

    private static void runWithEnvironment(Context context, Bundle result, String name,
                                           File libraryDirectory, Map<String, String> extraEnvironment,
                                           String... arguments) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(Arrays.asList(arguments));
        builder.directory(context.getFilesDir());
        builder.environment().put("LD_LIBRARY_PATH", libraryDirectory.getAbsolutePath()
            + ":/system/bin:/opt/node");
        builder.environment().put("LD_PRELOAD", preload());
        builder.environment().putAll(extraEnvironment);
        builder.environment().put("SSL_CERT_FILE",
            new File(context.getFilesDir(), "rootfs/etc/ssl/cert.pem").getAbsolutePath());
        File log = new File(context.getCacheDir(), name + ".log");
        builder.redirectErrorStream(true).redirectOutput(log);
        long started = SystemClock.elapsedRealtime();
        Process process = builder.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException(name + " timed out");
        }
        result.putInt(name + "_exit", process.exitValue());
        result.putLong(name + "_ms", SystemClock.elapsedRealtime() - started);
        byte[] output = new byte[3000];
        try (FileInputStream input = new FileInputStream(log)) {
            int count = input.read(output);
            if (count > 0) result.putString(name + "_output", new String(output, 0, count, "UTF-8"));
        }
    }

    private static String preload() {
        return String.join(":", "libtalloc.so", "libandroid-shmem.so", "libc++_shared.so", "libz.so",
            "libcrypto.so", "libssl.so", "libicudata.so", "libicuuc.so", "libicui18n.so");
    }
}
