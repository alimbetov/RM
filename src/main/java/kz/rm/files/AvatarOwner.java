package kz.rm.files;
public enum AvatarOwner {
    CUSTOMER("CRM_CUSTOMER_AVATAR"),CONTACT("CRM_CONTACT_AVATAR"),EMPLOYEE("IAM_EMPLOYEE_AVATAR");
    private final String storageType;
    AvatarOwner(String storageType){this.storageType=storageType;}
    String storageType(){return storageType;}
    static AvatarOwner fromStorageType(String type){
        for(var value:values())if(value.storageType.equals(type))return value;
        return null;
    }
}
