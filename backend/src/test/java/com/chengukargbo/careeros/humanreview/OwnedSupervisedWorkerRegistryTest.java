package com.chengukargbo.careeros.humanreview;
import static org.mockito.Mockito.*;import java.util.concurrent.*;import java.util.stream.Stream;import org.junit.jupiter.api.Test;
class OwnedSupervisedWorkerRegistryTest {
 @Test void terminatesOnlyOwnedApplicationAndIsIdempotent()throws Exception{var registry=new OwnedSupervisedWorkerRegistry();Process a=mock(Process.class),b=mock(Process.class);when(a.onExit()).thenReturn(new CompletableFuture<>());when(b.onExit()).thenReturn(new CompletableFuture<>());when(a.descendants()).thenReturn(Stream.empty());when(a.waitFor(2,TimeUnit.SECONDS)).thenReturn(false,false);registry.register(1L,a);registry.register(2L,b);registry.stop(1L);registry.stop(1L);verify(a).destroy();verify(a).destroyForcibly();verify(b,never()).destroy();verify(b,never()).destroyForcibly();}
 @Test void gracefulWorkerExitDoesNotForceKill()throws Exception{Process a=mock(Process.class);when(a.descendants()).thenReturn(Stream.empty());when(a.waitFor(2,TimeUnit.SECONDS)).thenReturn(true);OwnedSupervisedWorkerRegistry.stopProcess(a);verify(a,never()).destroyForcibly();}
}
