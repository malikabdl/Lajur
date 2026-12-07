package com.adasplus.data;

/* KONTRAK JNI libAdasLib.so — nama class & field (nama + tipe) HARUS identik
 * dengan smali F-Vision com/adasplus/data. Native membaca/menulis field via
 * GetFieldID dan membuat objek via konstruktor ()V. Diverifikasi oleh
 * scripts/verify_jni_contract.py. JANGAN rename / ubah tipe. */
public class DataHead {
    private long boottime;
    private String carid;
    private String imei;
    private String insureid;
    private String prodid;
    private String userid;
    private String usernum;
    private String version;

    public DataHead() {
    }

    public long getBoottime() { return boottime; }
    public String getCarid() { return carid; }
    public String getImei() { return imei; }
    public String getInsureid() { return insureid; }
    public String getProdid() { return prodid; }
    public String getUserid() { return userid; }
    public String getUsernum() { return usernum; }
    public String getVersion() { return version; }

    public void setBoottime(long v) { this.boottime = v; }
    public void setCarid(String v) { this.carid = v; }
    public void setImei(String v) { this.imei = v; }
    public void setInsureid(String v) { this.insureid = v; }
    public void setProdid(String v) { this.prodid = v; }
    public void setUserid(String v) { this.userid = v; }
    public void setUsernum(String v) { this.usernum = v; }
    public void setVersion(String v) { this.version = v; }
}
