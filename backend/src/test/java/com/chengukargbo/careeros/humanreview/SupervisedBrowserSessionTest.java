package com.chengukargbo.careeros.humanreview;
import static org.assertj.core.api.Assertions.*;import org.junit.jupiter.api.Test;
class SupervisedBrowserSessionTest{
 @Test void usesOpaqueIdentityAndVersionedCommandsWithoutProviderInternals(){var value=new SupervisedBrowserSession(8L,19L);assertThat(value.getOpaqueId()).hasSize(36);assertThat(value.getState()).isEqualTo(SupervisedBrowserSession.State.INITIALIZED);value.command(SupervisedBrowserSession.Command.FOCUS);assertThat(value.getCommandVersion()).isEqualTo(1);value.acknowledge(1);assertThat(value.getCommand()).isEqualTo(SupervisedBrowserSession.Command.NONE);}
 @Test void endedSessionRejectsCommands(){var value=new SupervisedBrowserSession(8L,19L);value.state(SupervisedBrowserSession.State.ENDED);assertThatThrownBy(()->value.command(SupervisedBrowserSession.Command.HAND_BACK)).hasMessageContaining("ended");}
 @Test void recordsOnlyExactProviderFinalizationStates(){var value=new SupervisedBrowserSession(8L,19L);value.finalizationState("READY");assertThat(value.getFinalizationState()).isEqualTo("READY");assertThatThrownBy(()->value.finalizationState("SUBMITTED")).hasMessageContaining("Unsupported");}
}
