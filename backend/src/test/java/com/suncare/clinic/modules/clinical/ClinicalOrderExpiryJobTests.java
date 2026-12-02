package com.suncare.clinic.modules.clinical;

import com.suncare.clinic.modules.clinical.service.ClinicalOrderExpiryJob;
import com.suncare.clinic.modules.clinical.service.ClinicalOrderExpiryService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClinicalOrderExpiryJobTests {
    private ApplicationContextRunner context(ClinicalOrderExpiryService service) {
        return new ApplicationContextRunner().withUserConfiguration(ClinicalOrderExpiryJob.class)
                .withBean(ClinicalOrderExpiryService.class,()->service);
    }

    @Test void doesNotRegisterSchedulerWithoutExplicitOptIn() {
        var service=mock(ClinicalOrderExpiryService.class);
        context(service).run(c->{assertTrue(c.getBeansOfType(ClinicalOrderExpiryJob.class).isEmpty());});
        context(service).withPropertyValues("suncare.clinical.expiry-enabled=false")
                .run(c->{assertTrue(c.getBeansOfType(ClinicalOrderExpiryJob.class).isEmpty());});
        verifyNoInteractions(service);
    }

    @Test void registersScheduledTaskOnlyWhenEnabledAndDelegatesToBatchService() {
        var service=mock(ClinicalOrderExpiryService.class);
        context(service).withPropertyValues("suncare.clinical.expiry-enabled=true",
                "suncare.clinical.expiry-initial-delay-ms=3600000").run(c->{
                    assertEquals(1,c.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks().size());
                    c.getBean(ClinicalOrderExpiryJob.class).refresh();
                    verify(service).refresh();
                });
    }
}
