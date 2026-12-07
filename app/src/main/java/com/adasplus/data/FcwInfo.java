package com.adasplus.data;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class FcwInfo {
    private CarInfo[] car;
    private int carNum;
    private int state;

    public FcwInfo() {
    }

    public CarInfo[] getCar() { return car; }
    public int getCarNum() { return carNum; }
    public int getState() { return state; }
    public void setCar(CarInfo[] car) { this.car = car; }
    public void setCarNum(int carNum) { this.carNum = carNum; }
    public void setState(int state) { this.state = state; }
}
