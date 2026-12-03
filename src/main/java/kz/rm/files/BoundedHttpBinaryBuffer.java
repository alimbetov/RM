package kz.rm.files;

import java.io.ByteArrayOutputStream;

/** Qualification transport: bounded in-memory response, verified before HTTP commit. */
public final class BoundedHttpBinaryBuffer extends ByteArrayOutputStream {
    private final int maximum;
    public BoundedHttpBinaryBuffer(int maximum) {
        if(maximum<1 || maximum>26214400)throw new IllegalArgumentException("Invalid binary bound");
        this.maximum=maximum;
    }
    @Override public synchronized void write(int value) {
        if(size()>=maximum)throw new IllegalStateException("Binary response limit exceeded");
        super.write(value);
    }
    @Override public synchronized void write(byte[] bytes,int offset,int length) {
        if(length<0 || length>maximum-size())throw new IllegalStateException("Binary response limit exceeded");
        super.write(bytes,offset,length);
    }
}
