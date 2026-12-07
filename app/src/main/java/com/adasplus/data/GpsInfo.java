package com.adasplus.data;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class GpsInfo {
    private int flag;
    private float heading;
    private float lat;
    private float lon;
    private float speed;
    private long time;

    public GpsInfo() {
    }

    public int getFlag() { return flag; }
    public float getHeading() { return heading; }
    public float getLat() { return lat; }
    public float getLon() { return lon; }
    public float getSpeed() { return speed; }
    public long getTime() { return time; }

    public void setFlag(int v) { this.flag = v; }
    public void setHeading(float v) { this.heading = v; }
    public void setLat(float v) { this.lat = v; }
    public void setLon(float v) { this.lon = v; }
    public void setSpeed(float v) { this.speed = v; }
    public void setTime(long v) { this.time = v; }
}
