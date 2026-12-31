package com.deozin.smcpad;

/** SINCO/M-VAVE USB-MIDI service protocol (open-smc-pad docs/sinco-protocol.md).
 *  Packet: 00 59 | cmd | len24 LE | payload | ~sum(payload), bit-packed
 *  LSB-first into 7-bit bytes, wrapped F0..F7, on "SMC-PAD-Private" port.
 *  READ-ONLY use here: query name/version (0x11) and flash read (0x23) for
 *  preset backup. No erase/write/upgrade commands are ever sent. */
public class Sinco {
    public static byte[] makePacket(int cmd, byte[] payload){
        int n=payload.length, sum=0;
        for(byte b:payload)sum+=b&0xff;
        byte[] p=new byte[7+n];
        p[0]=0;p[1]=0x59;p[2]=(byte)cmd;
        p[3]=(byte)n;p[4]=(byte)(n>>8);p[5]=(byte)(n>>16);
        System.arraycopy(payload,0,p,6,n);
        p[6+n]=(byte)(~sum&0xff);
        return p;
    }
    public static byte[] pack7(byte[] data){
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        out.write(0xf0);
        int acc=0,nbits=0;
        for(byte b:data){
            acc|=(b&0xff)<<nbits; nbits+=8;
            while(nbits>=7){ out.write(acc&0x7f); acc>>=7; nbits-=7; }
        }
        if(nbits>0)out.write(acc&0x7f);
        out.write(0xf7);
        return out.toByteArray();
    }
    public static byte[] unpack7(byte[] sysex,int off,int len){
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        int acc=0,nbits=0;
        for(int i=off;i<off+len;i++){
            int b=sysex[i]&0xff;
            if(b==0xf0||b==0xf7)continue;
            acc|=(b&0x7f)<<nbits; nbits+=7;
            while(nbits>=8){ out.write(acc&0xff); acc>>=8; nbits-=8; }
        }
        return out.toByteArray();
    }
    public static class Reply{ public int cmd; public byte[] payload; public boolean chkOk; }
    public static Reply parse(byte[] pkt){
        if(pkt.length<7||pkt[0]!=0||pkt[1]!=0x59)return null;
        Reply r=new Reply(); r.cmd=pkt[2]&0xff;
        int n=(pkt[3]&0xff)|((pkt[4]&0xff)<<8)|((pkt[5]&0xff)<<16);
        if(pkt.length<6+n)return null;
        r.payload=new byte[n]; System.arraycopy(pkt,6,r.payload,0,n);
        int sum=0; for(byte b:r.payload)sum+=b&0xff;
        r.chkOk=pkt.length>6+n&&(pkt[6+n]&0xff)==(~sum&0xff);
        return r;
    }
    public static byte[] queryVersion(){ return pack7(makePacket(0x11,new byte[0])); }
    /** Flash read (cmd 0x23): payload type u8, addr u32 LE, len u24 LE. */
    public static byte[] flashRead(int addr,int len){
        byte[] p=new byte[8];
        p[0]=0;
        p[1]=(byte)addr;p[2]=(byte)(addr>>8);p[3]=(byte)(addr>>16);p[4]=(byte)(addr>>24);
        p[5]=(byte)len;p[6]=(byte)(len>>8);p[7]=(byte)(len>>16);
        return pack7(makePacket(0x23,p));
    }
    public static final int PRESET_BASE=0x77000, PRESET_SIZE=3539, PRESET_COUNT=8;
}
