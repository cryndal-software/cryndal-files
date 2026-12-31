package com.cryndal.files.shizuku;

import android.os.ParcelFileDescriptor;

interface IShizukuFileService {
    void destroy();
    int getUid();
    String[] listEntries(String dirPath);
    boolean exists(String path);
    boolean isDirectory(String path);
    boolean mkdirs(String path);
    boolean createNewFile(String path);
    boolean deletePath(String path);
    boolean renamePath(String oldPath, String newPath);
    boolean copyPath(String srcPath, String dstPath);
    ParcelFileDescriptor openRead(String path);
    ParcelFileDescriptor openWrite(String path);
    int createInstallSession(long totalSizeBytes);
    String writeInstallSession(int sessionId, String splitName, long sizeBytes, in ParcelFileDescriptor pfd);
    String commitInstallSession(int sessionId);
    void abandonInstallSession(int sessionId);
}
