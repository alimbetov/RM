package kz.rm.files;
import java.util.UUID;
/** Metadata only. Binary admission is independent. */
public record AvatarReference(UUID attachmentId,UUID fileId,String mimeType){
    static AvatarReference empty(){return new AvatarReference(null,null,null);}
}
