package com.adasplus.data;

import android.graphics.Point;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class LaneInfo {
    private int isCredible;
    private Point[] points;

    public LaneInfo() {
    }

    public int getIsCredible() { return isCredible; }
    public Point[] getPoints() { return points; }
    public void setIsCredible(int isCredible) { this.isCredible = isCredible; }
    public void setPoints(Point[] points) { this.points = points; }
}
