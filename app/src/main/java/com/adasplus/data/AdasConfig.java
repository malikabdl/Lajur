package com.adasplus.data;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class AdasConfig {
    private int dfwMinVelocity;
    private int dfwSensitivity;
    private int fcwMinVelocity;
    private int fcwSensitivity;
    private int isCalibCredible;
    private int isDfwEnable;
    private int isFcwEnable;
    private int isLdwEnable;
    private int isPedEnable;
    private int isStopgoEnable;
    private int ldwMinVelocity;
    private int ldwSensitivity;
    private int pedMinVelocity;
    private int pedSensitivity;
    private float vehicleHeight;
    private float vehicleWidth;
    private float x;   // titik hilang (vanishing point) X, ruang 640x360
    private float y;   // titik hilang Y

    public AdasConfig() {
    }

    public int getDfwMinVelocity() { return dfwMinVelocity; }
    public int getDfwSensitivity() { return dfwSensitivity; }
    public int getFcwMinVelocity() { return fcwMinVelocity; }
    public int getFcwSensitivity() { return fcwSensitivity; }
    public int getIsCalibCredible() { return isCalibCredible; }
    public int getIsDfwEnable() { return isDfwEnable; }
    public int getIsFcwEnable() { return isFcwEnable; }
    public int getIsLdwEnable() { return isLdwEnable; }
    public int getIsPedEnable() { return isPedEnable; }
    public int getIsStopgoEnable() { return isStopgoEnable; }
    public int getLdwMinVelocity() { return ldwMinVelocity; }
    public int getLdwSensitivity() { return ldwSensitivity; }
    public int getPedMinVelocity() { return pedMinVelocity; }
    public int getPedSensitivity() { return pedSensitivity; }
    public float getVehicleHeight() { return vehicleHeight; }
    public float getVehicleWidth() { return vehicleWidth; }
    public float getX() { return x; }
    public float getY() { return y; }

    public void setDfwMinVelocity(int v) { this.dfwMinVelocity = v; }
    public void setDfwSensitivity(int v) { this.dfwSensitivity = v; }
    public void setFcwMinVelocity(int v) { this.fcwMinVelocity = v; }
    public void setFcwSensitivity(int v) { this.fcwSensitivity = v; }
    public void setIsCalibCredible(int v) { this.isCalibCredible = v; }
    public void setIsDfwEnable(int v) { this.isDfwEnable = v; }
    public void setIsFcwEnable(int v) { this.isFcwEnable = v; }
    public void setIsLdwEnable(int v) { this.isLdwEnable = v; }
    public void setIsPedEnable(int v) { this.isPedEnable = v; }
    public void setIsStopgoEnable(int v) { this.isStopgoEnable = v; }
    public void setLdwMinVelocity(int v) { this.ldwMinVelocity = v; }
    public void setLdwSensitivity(int v) { this.ldwSensitivity = v; }
    public void setPedMinVelocity(int v) { this.pedMinVelocity = v; }
    public void setPedSensitivity(int v) { this.pedSensitivity = v; }
    public void setVehicleHeight(float v) { this.vehicleHeight = v; }
    public void setVehicleWidth(float v) { this.vehicleWidth = v; }
    public void setX(float v) { this.x = v; }
    public void setY(float v) { this.y = v; }
}
