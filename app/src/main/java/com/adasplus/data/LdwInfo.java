package com.adasplus.data;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class LdwInfo {
    private LaneInfo left;
    private LaneInfo right;
    private int state;

    public LdwInfo() {
    }

    public LaneInfo getLeft() { return left; }
    public LaneInfo getRight() { return right; }
    public int getState() { return state; }
    public void setLeft(LaneInfo left) { this.left = left; }
    public void setRight(LaneInfo right) { this.right = right; }
    public void setState(int state) { this.state = state; }
}
