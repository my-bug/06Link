package android.content;

public class Context {
    public Context getApplicationContext() { return this; }
    public java.io.File getExternalFilesDir(String type) {
        return new java.io.File(System.getProperty("java.io.tmpdir"), "external");
    }
    public java.io.File getFilesDir() {
        return new java.io.File(System.getProperty("java.io.tmpdir"), "internal");
    }
}
