package eu.athelion.dailyrewards.manager.backend;

import eu.athelion.dailyrewards.DailyRewardsPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Provides JDBC drivers the server does not ship. Spigot and Paper only bundle the
 * MySQL driver, so the MariaDB and PostgreSQL drivers are downloaded from Maven
 * Central into the plugin's libs folder on first use and checked against a pinned
 * checksum before they are loaded.
 */
public final class DriverLoader {
    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";

    private static URLClassLoader classLoader;

    private DriverLoader() {
    }

    public enum Driver {
        MARIADB("org.mariadb.jdbc", "mariadb-java-client", "3.5.6",
                "8ed7a307cfdb58c7d08983440411e178730cab04", "org.mariadb.jdbc.Driver"),
        POSTGRESQL("org.postgresql", "postgresql", "42.7.4",
                "264310fd7b2cd76738787dc0b9f7ea2e3b11adc1", "org.postgresql.Driver");

        private final String groupId;
        private final String artifactId;
        private final String version;
        private final String sha1;
        private final String driverClass;

        Driver(String groupId, String artifactId, String version, String sha1, String driverClass) {
            this.groupId = groupId;
            this.artifactId = artifactId;
            this.version = version;
            this.sha1 = sha1;
            this.driverClass = driverClass;
        }

        public String getDriverClass() {
            return driverClass;
        }

        private String getFileName() {
            return artifactId + "-" + version + ".jar";
        }

        private String getUrl() {
            return MAVEN_CENTRAL + groupId.replace('.', '/') + "/" + artifactId + "/" + version + "/" + getFileName();
        }
    }

    /**
     * Returns a class loader that can see the driver: the plugin's own one when the
     * server already provides it, otherwise one backed by the downloaded jar.
     */
    public static ClassLoader load(Driver driver) throws IOException {
        final ClassLoader pluginClassLoader = DriverLoader.class.getClassLoader();
        if (isPresent(driver.getDriverClass(), pluginClassLoader)) {
            return pluginClassLoader;
        }

        final File libsFolder = new File(DailyRewardsPlugin.get().getDataFolder(), "libs");
        if (!libsFolder.isDirectory() && !libsFolder.mkdirs()) {
            throw new IOException("Cannot create " + libsFolder);
        }

        final File jar = new File(libsFolder, driver.getFileName());
        if (!jar.isFile() || !driver.sha1.equals(sha1(jar))) {
            download(driver, jar);
        }

        close();
        classLoader = new URLClassLoader(new URL[]{jar.toURI().toURL()}, pluginClassLoader);
        if (!isPresent(driver.getDriverClass(), classLoader)) {
            throw new IOException(driver.getFileName() + " does not contain " + driver.getDriverClass());
        }
        return classLoader;
    }

    public static void close() {
        if (classLoader == null) return;
        try {
            classLoader.close();
        } catch (IOException ignored) {
        }
        classLoader = null;
    }

    private static void download(Driver driver, File target) throws IOException {
        DailyRewardsPlugin.get().getLogger().info("Downloading " + driver.getFileName() + " from Maven Central...");

        final File temporary = new File(target.getParentFile(), target.getName() + ".part");
        final HttpURLConnection connection = (HttpURLConnection) new URL(driver.getUrl()).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(30_000);
        connection.setRequestProperty("User-Agent", "DailyRewards");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("Download of " + driver.getUrl() + " failed with HTTP " + connection.getResponseCode());
            }
            try (InputStream in = connection.getInputStream()) {
                Files.copy(in, temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            connection.disconnect();
        }

        final String checksum = sha1(temporary);
        if (!driver.sha1.equals(checksum)) {
            Files.deleteIfExists(temporary.toPath());
            throw new IOException("Checksum mismatch for " + driver.getFileName() + " (expected " + driver.sha1 + ", got " + checksum + ")");
        }

        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        DailyRewardsPlugin.get().getLogger().info("Downloaded " + driver.getFileName() + ".");
    }

    private static boolean isPresent(String className, ClassLoader loader) {
        try {
            Class.forName(className, false, loader);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static String sha1(File file) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }

        try (InputStream in = Files.newInputStream(file.toPath())) {
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }

        final StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format(Locale.ROOT, "%02x", b));
        }
        return hex.toString();
    }
}
