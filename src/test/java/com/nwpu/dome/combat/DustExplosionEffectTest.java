
package com.nwpu.dome.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DustExplosionEffectTest {

    @Test
    void shouldCreateEightParticlesAtExplosionCenter() {
        DustExplosionEffect effect =
                new DustExplosionEffect(100.0, 200.0);

        var particles = effect.getParticles();

        assertEquals(8, particles.size());

        for (var particle : particles) {
            assertEquals(100.0, particle.x(), 1e-9);
            assertEquals(200.0, particle.y(), 1e-9);
            assertTrue(particle.radius() > 0.0);
            assertEquals(1.0, particle.opacity(), 1e-9);
        }
    }

    @Test
    void particlesShouldExpandAfterUpdate() {
        DustExplosionEffect effect =
                new DustExplosionEffect(100.0, 200.0);

        effect.update(0.275);

        var particles = effect.getParticles();

        assertEquals(8, particles.size());

        double distance = Math.hypot(
                particles.get(0).x() - 100.0,
                particles.get(0).y() - 200.0
        );

        assertTrue(distance > 0.0);
        assertTrue(distance < 36.0);
    }

    @Test
    void effectShouldFadeOutOverTime() {
        DustExplosionEffect effect =
                new DustExplosionEffect(100.0, 200.0);

        effect.update(0.275);

        var particle = effect.getParticles().get(0);

        assertTrue(particle.opacity() < 1.0);
        assertTrue(particle.opacity() > 0.0);
    }

    @Test
    void effectShouldFinishAfterDuration() {
        DustExplosionEffect effect =
                new DustExplosionEffect(100.0, 200.0);

        assertFalse(effect.isFinished());

        effect.update(0.55);

        assertTrue(effect.isFinished());
        assertEquals(1.0, effect.getProgress(), 1e-9);
    }

    @Test
    void progressShouldNotExceedOne() {
        DustExplosionEffect effect =
                new DustExplosionEffect(100.0, 200.0);

        effect.update(2.0);

        assertEquals(1.0, effect.getProgress(), 1e-9);
        assertTrue(effect.isFinished());
    }

    @Test
    void negativeDeltaTimeShouldBeRejected() {
        DustExplosionEffect effect =
                new DustExplosionEffect(100.0, 200.0);

        assertThrows(
                IllegalArgumentException.class,
                () -> effect.update(-0.1)
        );
    }

    @Test
    void invalidCoordinatesShouldBeRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new DustExplosionEffect(
                        Double.NaN,
                        100.0
                )
        );
    }
}
