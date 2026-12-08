package kz.rm.url;

import java.util.UUID;
import kz.rm.crm.CrmCommunicationUrlService;
import kz.rm.crm.CrmEmailUnsubscribeService;
import kz.rm.iam.VerifiedActor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CrmCommunicationUrlServiceTest {
    @Test void gatesBeforeTokenIssuanceAndRedactsPreferenceLinks() {
        var consent=mock(CrmEmailUnsubscribeService.class);
        var actor=mock(VerifiedActor.class);
        var tenant=UUID.randomUUID();
        var contact=UUID.randomUUID();
        var token="a".repeat(43);
        var insecure=new PublicUrlResolver(new RmUrlProperties("http","localhost",8080,""));
        var secure=new PublicUrlResolver(new RmUrlProperties("https","rm.example.kz",443,"/rm"));
        assertThrows(IllegalStateException.class,()->new CrmCommunicationUrlService(consent,
            new BusinessUrlResolver(insecure),insecure,true).issuePreferences(actor,tenant,contact));
        assertThrows(IllegalStateException.class,()->new CrmCommunicationUrlService(consent,
            new BusinessUrlResolver(secure),secure,false).issuePreferences(actor,tenant,contact));
        verifyNoInteractions(consent);
        when(consent.issuePreferences(actor,tenant,contact)).thenReturn(token);
        var service=new CrmCommunicationUrlService(consent,new BusinessUrlResolver(secure),secure,true);
        var links=service.issuePreferences(actor,tenant,contact);
        assertEquals("https://rm.example.kz/rm/api/v1/public/communications/preferences/"+token,links.preferences().toString());
        assertEquals("https://rm.example.kz/rm/api/v1/public/communications/unsubscribe-all/"+token,links.unsubscribeAll().toString());
        assertFalse(links.toString().contains(token));
        verify(consent).issuePreferences(actor,tenant,contact);
    }
}
