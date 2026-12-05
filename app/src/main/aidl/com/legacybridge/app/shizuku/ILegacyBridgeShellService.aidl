package com.legacybridge.app.shizuku;

interface ILegacyBridgeShellService {
    void destroy() = 16777114;

    String installApksBypassSdk(in String[] apkPaths, boolean bypassLowTargetSdk, boolean grantAllPermissions) = 1;

    String deployObbFile(String sourceObbPath, String packageName, String obbFileName) = 2;

    String setAngleDriver(String packageName, String driverMode) = 3;

    String getAngleDriver(String packageName) = 4;

    String setGameInterventions(String packageName, int fps, String downscaleFactor, String gameMode) = 5;

    String grantLegacyStorageAccess(String packageName) = 6;

    String capturePackageLogcat(String packageName, int maxLines) = 7;
}
