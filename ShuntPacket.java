package lk.kdu.smartshunt;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 20-byte BLE packet from the XIAO nRF52840 (little-endian).
 * Must match struct ShuntPacket in SmartShunt_BLE_XIAO_v2.ino
 *
 *  0 int16  P1 mmHg x100        10 uint16 CPR
 *  2 int16  P2 mmHg x100        12 int16  pitch deg x10
 *  4 int16  flow 0.1 ul/min     14 int16  roll  deg x10
 *  6 int32  encoder count       16 uint8  valve 0 closed 1 open 2 moving 3 fault
 *                               17 uint8  flags b0 high b1 low b2 blockage b3 sensor err
 *                                               b4 manual  b5..7 posture
 *                               18 uint16 seq
 */
final class ShuntPacket {
    static final int SIZE = 20;

    float p1, p2;          // mmHg (raw, at the sensors)
    float flowUlMin;       // micro-litres per minute
    int enc;               // encoder count
    int cpr;               // counts per output revolution
    float pitch, roll;     // degrees
    int valve;             // 0..3
    int flags;
    int posture;           // 0 supine 1 upright 2 left 3 right 4 prone 7 unknown
    boolean manual;
    int seq;

    static ShuntPacket parse(byte[] b) {
        if (b == null || b.length < SIZE) return null;
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        ShuntPacket p = new ShuntPacket();
        p.p1 = bb.getShort(0) / 100f;
        p.p2 = bb.getShort(2) / 100f;
        p.flowUlMin = bb.getShort(4) / 10f;
        p.enc = bb.getInt(6);
        p.cpr = bb.getShort(10) & 0xFFFF;
        p.pitch = bb.getShort(12) / 10f;
        p.roll = bb.getShort(14) / 10f;
        p.valve = b[16] & 0xFF;
        p.flags = b[17] & 0xFF;
        p.seq = bb.getShort(18) & 0xFFFF;
        p.posture = (p.flags >> 5) & 0x07;
        p.manual = (p.flags & 0x10) != 0;
        return p;
    }

    /** Used by demo mode – builds a real packet so the parser is exercised too. */
    static byte[] build(float p1, float p2, float flowUlMin, int enc, int cpr,
                        float pitch, float roll, int valve, int flags, int seq) {
        ByteBuffer bb = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bb.putShort((short) Math.round(p1 * 100));
        bb.putShort((short) Math.round(p2 * 100));
        bb.putShort((short) Math.round(flowUlMin * 10));
        bb.putInt(enc);
        bb.putShort((short) cpr);
        bb.putShort((short) Math.round(pitch * 10));
        bb.putShort((short) Math.round(roll * 10));
        bb.put((byte) valve);
        bb.put((byte) flags);
        bb.putShort((short) seq);
        return bb.array();
    }

    double revolutions() { return cpr > 0 ? (double) enc / cpr : 0; }

    double shaftAngleDeg() { return revolutions() * 360.0; }

    boolean highIcp()   { return (flags & 0x01) != 0; }
    boolean lowIcp()    { return (flags & 0x02) != 0; }
    boolean blockage()  { return (flags & 0x04) != 0; }
    boolean sensorErr() { return (flags & 0x08) != 0; }
}
