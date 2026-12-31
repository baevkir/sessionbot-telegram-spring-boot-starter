package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.guard.GuardContext;
import io.github.baevkir.sessionbot.guard.Guarded;
import org.junit.jupiter.api.Test;
import org.springframework.util.ReflectionUtils;
import reactor.core.publisher.Mono;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class GuardResolverTest {

    static class AllowGuard implements CommandGuard {
        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(true);
        }
    }

    static class OtherGuard implements CommandGuard {
        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(true);
        }
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @Guarded(AllowGuard.class)
    @interface AllowOnly {
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @Guarded(OtherGuard.class)
    @interface OtherOnly {
    }

    @Target({ElementType.TYPE, ElementType.METHOD})
    @Retention(RetentionPolicy.RUNTIME)
    @Guarded(AllowGuard.class)
    @interface AllowMethod {
    }

    static class Plain {
    }

    @Guarded(AllowGuard.class)
    static class Direct {
    }

    static class DirectChild extends Direct {
    }

    @AllowOnly
    static class Meta {
    }

    @AllowOnly
    @OtherOnly
    static class TwoMeta {
    }

    @AllowOnly
    @Guarded({AllowGuard.class, OtherGuard.class})
    static class DirectAndMetaOverlap {
    }

    @Guarded(AllowGuard.class)
    static class GuardedMethods {
        @Guarded(OtherGuard.class)
        public void other() {
        }

        public void open() {
        }

        @Guarded(AllowGuard.class)
        public void again() {
        }
    }

    static class MetaMethod {
        @AllowMethod
        public void act() {
        }
    }

    static class PlainParent {
        public void act() {
        }
    }

    @Guarded(AllowGuard.class)
    static class GuardedChild extends PlainParent {
    }

    interface GuardedContract {
        @Guarded(OtherGuard.class)
        void act();
    }

    static class ContractImpl implements GuardedContract {
        @Override
        public void act() {
        }
    }

    static class GuardedMethodParent {
        @Guarded(OtherGuard.class)
        public void act() {
        }
    }

    static class OverridingChild extends GuardedMethodParent {
        @Override
        public void act() {
        }
    }

    @Test
    void aPlainCommandHasNoGuards() {
        assertThat(GuardResolver.guardTypes(Plain.class)).isEmpty();
    }

    @Test
    void aDirectAnnotationIsFound() {
        assertThat(GuardResolver.guardTypes(Direct.class)).containsExactly(AllowGuard.class);
    }

    @Test
    void aSubclassInheritsItsParentsGuards() {
        // Spring hands us CGLIB subclasses of @Configuration-style beans; the guard must survive that.
        assertThat(GuardResolver.guardTypes(DirectChild.class)).containsExactly(AllowGuard.class);
    }

    @Test
    void aMetaAnnotationIsFound() {
        assertThat(GuardResolver.guardTypes(Meta.class)).containsExactly(AllowGuard.class);
    }

    @Test
    void twoMetaAnnotationsCombine() {
        assertThat(GuardResolver.guardTypes(TwoMeta.class))
            .containsExactlyInAnyOrder(AllowGuard.class, OtherGuard.class);
    }

    @Test
    void aGuardNamedTwiceIsListedOnce() {
        assertThat(GuardResolver.guardTypes(DirectAndMetaOverlap.class))
            .containsExactlyInAnyOrder(AllowGuard.class, OtherGuard.class);
    }

    @Test
    void aMethodGuardFollowsItsClassGuards() {
        assertThat(GuardResolver.guardTypes(GuardedMethods.class, method(GuardedMethods.class, "other")))
            .containsExactly(AllowGuard.class, OtherGuard.class);
    }

    @Test
    void aMethodWithoutAGuardHasItsClassGuards() {
        assertThat(GuardResolver.guardTypes(GuardedMethods.class, method(GuardedMethods.class, "open")))
            .containsExactly(AllowGuard.class);
    }

    @Test
    void aMetaGuardOnAMethodIsFound() {
        assertThat(GuardResolver.guardTypes(MetaMethod.class, method(MetaMethod.class, "act")))
            .containsExactly(AllowGuard.class);
    }

    @Test
    void aGuardOnTheClassAndTheMethodIsOneGuard() {
        assertThat(GuardResolver.guardTypes(GuardedMethods.class, method(GuardedMethods.class, "again")))
            .containsExactly(AllowGuard.class);
    }

    @Test
    void aBeanGuardCoversAMethodItInherits() {
        assertThat(GuardResolver.guardTypes(GuardedChild.class, method(PlainParent.class, "act")))
            .containsExactly(AllowGuard.class);
    }

    @Test
    void aGuardOnAnOverriddenOrInterfaceMethodIsFound() {
        assertThat(GuardResolver.guardTypes(ContractImpl.class, method(ContractImpl.class, "act")))
            .containsExactly(OtherGuard.class);
        assertThat(GuardResolver.guardTypes(OverridingChild.class, method(OverridingChild.class, "act")))
            .containsExactly(OtherGuard.class);
    }

    private static Method method(Class<?> type, String name) {
        Method method = ReflectionUtils.findMethod(type, name);
        assertThat(method).isNotNull();
        return method;
    }
}
