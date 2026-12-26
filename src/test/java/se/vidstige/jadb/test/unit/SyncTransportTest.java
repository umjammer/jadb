package se.vidstige.jadb.test.unit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import se.vidstige.jadb.JadbException;
import se.vidstige.jadb.SyncTransport;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


class SyncTransportTest {

    private static void packet(ByteArrayOutputStream out, String id, byte[] data) {
        out.writeBytes(id.getBytes(StandardCharsets.US_ASCII));
        int n = data.length;
        out.writeBytes(new byte[] {(byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) (n >> 24)}); // little endian
        out.writeBytes(data);
    }

    private static byte[] packets(byte[]... chunks) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] chunk : chunks) packet(out, "DATA", chunk);
        packet(out, "DONE", new byte[0]);
        return out.toByteArray();
    }

    private static InputStream open(InputStream in) {
        return new SyncTransport(new DataOutputStream(new ByteArrayOutputStream()), new DataInputStream(in)).readChunks(() -> {});
    }

    private static byte[] allBytes() {
        byte[] data = new byte[256];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        return data;
    }

    /** 0xff is data, not the end of the stream */
    @Test
    void singleByteReadIsUnsigned() throws IOException {
        InputStream in = open(new ByteArrayInputStream(packets(new byte[] {(byte) 0xff, 1}, allBytes())));
        assertEquals(0xff, in.read());
        assertEquals(1, in.read());
        for (int i = 0; i < 256; i++) assertEquals(i, in.read());
        assertEquals(-1, in.read());
        assertEquals(-1, in.read(), "still the end");
    }

    @Test
    void bulkReadAcrossChunks() throws IOException {
        byte[] data = allBytes();
        InputStream in = open(new ByteArrayInputStream(packets(
                Arrays.copyOfRange(data, 0, 100), new byte[0], Arrays.copyOfRange(data, 100, 256))));
        byte[] b = new byte[70];
        assertEquals(0, in.read(b, 0, 0));
        assertEquals(60, in.read(b, 5, 60));
        assertArrayEquals(Arrays.copyOfRange(data, 0, 60), Arrays.copyOfRange(b, 5, 65));
        assertArrayEquals(Arrays.copyOfRange(data, 60, 256), in.readAllBytes());
        assertEquals(-1, in.read(b));
    }

    /** the next chunk is fetched only when the current one is used up */
    @Test
    void chunksAreFetchedOnDemand() throws IOException {
        ByteArrayInputStream source = new ByteArrayInputStream(packets(new byte[1000], new byte[1000]));
        InputStream in = open(source);
        int total = source.available();
        for (int i = 0; i < 1000; i++) in.read();
        assertEquals(total - 1008, source.available(), "one chunk only");
        in.read();
        assertEquals(total - 2016, source.available());
    }

    @Test
    void failure() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        packet(out, "FAIL", "no such file".getBytes(StandardCharsets.US_ASCII));
        InputStream in = open(new ByteArrayInputStream(out.toByteArray()));
        JadbException e = assertThrows(JadbException.class, in::read);
        assertEquals("no such file", e.getMessage());
    }
}
