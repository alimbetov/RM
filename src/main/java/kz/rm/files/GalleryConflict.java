package kz.rm.files;

/** Known gallery concurrency or command conflict; never exposes diagnostic text. */
public final class GalleryConflict extends RuntimeException {
    private final String code;
    GalleryConflict(String code){super(code);this.code=code;}
    public String code(){return code;}
}
