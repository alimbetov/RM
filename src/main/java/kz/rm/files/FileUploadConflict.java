package kz.rm.files;

/** Expected upload lifecycle conflict, distinct from an unknown internal failure. */
public final class FileUploadConflict extends IllegalStateException {
    private final String code;
    FileUploadConflict(String code){super(code);this.code=code;}
    public String code(){return code;}
}
