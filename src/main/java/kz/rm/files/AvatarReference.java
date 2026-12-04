package kz.rm.files;
import java.util.UUID;
/** Metadata only. Version counts durable attach and detach transitions, including empty states. */
public record AvatarReference(UUID attachmentId,UUID fileId,String mimeType,long rowVersion){
    static AvatarReference empty(long version){return new AvatarReference(null,null,null,version);}
}
