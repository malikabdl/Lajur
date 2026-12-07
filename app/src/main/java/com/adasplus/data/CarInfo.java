package com.adasplus.data;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class CarInfo {
    private RectInt carRect;
    private float dis;   // jarak (meter)
    private float s;     // kecepatan relatif (dipakai F-Vision untuk TTC)
    private int state;
    private float t;     // time-to-collision (detik)

    public CarInfo() {
    }

    public RectInt getCarRect() { return carRect; }
    public float getDis() { return dis; }
    public float getS() { return s; }
    public int getState() { return state; }
    public float getT() { return t; }
    public void setCarRect(RectInt carRect) { this.carRect = carRect; }
    public void setDis(float dis) { this.dis = dis; }
    public void setS(float s) { this.s = s; }
    public void setState(int state) { this.state = state; }
    public void setT(float t) { this.t = t; }
}
