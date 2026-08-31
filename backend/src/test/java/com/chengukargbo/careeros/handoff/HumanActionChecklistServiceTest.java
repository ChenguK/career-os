package com.chengukargbo.careeros.handoff;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;

class HumanActionChecklistServiceTest {
    private final HumanActionChecklistService service=new HumanActionChecklistService();
    @Test void captchaChecklistIsActualAndProtected(){var value=service.derive(new HumanActionChecklistService.State(true,false,false,false,true,false));
        assertThat(value.category()).isEqualTo(Category.COMPLETE_HUMAN_CHALLENGE);assertThat(value.protectedOrientationPeriod()).isEqualTo(HumanActionRequest.MINIMUM_ORIENTATION);
        assertThat(value.checklist()).anyMatch(item->item.contains("CAPTCHA")).noneMatch(item->item.contains("attachment"));}
    @Test void finalReviewDoesNotInventCaptchaResumeOrNarrative(){var value=service.derive(new HumanActionChecklistService.State(false,false,false,false,true,true));
        assertThat(value.category()).isEqualTo(Category.FINAL_APPLICATION_REVIEW);assertThat(String.join(" ",value.checklist())).doesNotContain("CAPTCHA","attachment","generated").contains("Nothing has been submitted");}
}
