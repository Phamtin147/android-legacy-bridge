package com.legacybridge.app.shizuku;

import android.os.ParcelFileDescriptor;

interface ILegacyBridgeShellService {
    void destroy() = 16777114;

    String installApksBypassSdk(in String[] apkPaths, boolean bypassLowTargetSdk, boolean grantAllPermissions) = 1;

    String deployObbFile(String sourceObbPath, String packageName, String obbFileName) = 2;

    String setAngleDriver(String packageName, String driverMode) = 3;

    String getAngleDriver(String packageName) = 4;

    String setGameInterventions(String packageName, int fps, String downscaleFactor, String gameMode) = 5;

    String grantLegacyStorageAccess(String packageName) = 6;

    String capturePackageLogcat(String packageName, int maxLines) = 7;

    String installApkFds(in ParcelFileDescriptor[] fds, in long[] sizes, boolean bypassLowTargetSdk, boolean grantAllPermissions) = 8;

    String inspectAppExternalData(String packageName) = 9;

    String backupAppExternalData(String packageName, String backupRootDir) = 10;

    String restoreAppExternalData(String packageName, String backupRootDir) = 11;

    String uninstallPackage(String packageName) = 12;
}
