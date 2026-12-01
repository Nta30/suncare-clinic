package com.suncare.clinic.modules.media;

import com.suncare.clinic.modules.media.service.ClinicalImageValidator;
import com.suncare.clinic.modules.media.service.ClinicalMediaPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

class ClinicalImageValidatorTests {
    private final ClinicalImageValidator validator=new ClinicalImageValidator(new ClinicalMediaPolicy(5242880,5));
    @Test void acceptsRealJpegAndPngAndStripsNonImagePayload() throws Exception {
        for(String format:new String[]{"jpg","png"}) {
            var out=new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),format,out);
            out.write("<script>not image data</script>".getBytes());
            var image=validator.validate(new MockMultipartFile("file","demo."+format,format.equals("jpg")?"image/jpeg":"image/png",out.toByteArray()));
            assertNotNull(ImageIO.read(new java.io.ByteArrayInputStream(image.bytes())));
            assertFalse(new String(image.bytes(),java.nio.charset.StandardCharsets.ISO_8859_1).contains("<script>"));
            assertEquals(64,image.hash().length());
        }
    }
    @Test void rejectsDisguisedWrongMimeUnsupportedAndTooLarge() {
        assertThrows(RuntimeException.class,()->validator.validate(new MockMultipartFile("file","fake.png","image/png","text".getBytes())));
        assertThrows(RuntimeException.class,()->validator.validate(new MockMultipartFile("file","fake.svg","image/svg+xml","<svg/>".getBytes())));
        assertThrows(RuntimeException.class,()->validator.validate(new MockMultipartFile("file","large.png","image/png",new byte[5242881])));
        assertThrows(RuntimeException.class,()->validator.validate(new MockMultipartFile("file","empty.png","image/png",new byte[0])));
        assertThrows(RuntimeException.class,()->validator.validate(new MockMultipartFile("file","../demo.png","image/png",new byte[1])));
    }
}
