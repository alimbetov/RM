package kz.rm.tasks;

public final class TaskConflictException extends IllegalStateException {
    private final String code;
    TaskConflictException(String code){super(code);this.code=code;}
    public String code(){return code;}
}
