// Included from the disposable copy of overflow::tests. No release code altered.
#[test]
fn audit_contact_waves() {
    use crate::prelude::{ColliderBuilder, PhysicsWorld, RigidBodyBuilder};
    let mut world = PhysicsWorld::new();
    world.integration_parameters.num_solver_iterations = 6;
    world.insert_collider(ColliderBuilder::cuboid(500.0, 0.5, 500.0), None);
    let mut all = Vec::new();
    for i in 0..12 {
        let x = (i % 4) as f32 * 24.0;
        let z = (i / 4) as f32 * 24.0;
        let deck = world.insert_body(RigidBodyBuilder::dynamic()
            .translation(Vector::new(x, 1.495, z))
            .linvel(Vector::new(0.65, -0.2, 0.1)));
        all.push(deck);
        world.insert_collider(ColliderBuilder::cuboid(8., 1., 8.), Some(deck));
        for j in 0..96 {
            let p = Vector::new(x + ((j%8) as f32-3.5)*1.75, 2.99 + (j/48) as f32,
                                z + ((j/8%6) as f32-2.5)*1.75);
            let h = world.insert_body(RigidBodyBuilder::dynamic().translation(p)
                .linvel(Vector::new(0.65, -0.1, 0.1)));
            world.insert_collider(ColliderBuilder::cuboid(0.5, 0.5, 0.5).density(0.25), Some(h));
            all.push(h);
        }
    }
    let mut fingerprint = 0xcbf29ce484222325_u64;
    for _ in 0..24 {
        world.step();
        for &h in &all {
            let rb = &world.bodies[h];
            for val in rb.translation().to_array().into_iter()
                    .chain(rb.linvel().to_array()).chain(rb.angvel().to_array()) {
                assert!(val.is_finite());
                fingerprint = (fingerprint ^ u64::from(val.to_bits())).wrapping_mul(1099511628211);
            }
            assert!(rb.translation().y > 1.3);
        }
    }
    std::eprintln!("AUDIT regular bodies={} steps=24 pool={} fingerprint={fingerprint:016x}",
        all.len(), rayon::current_num_threads());
}

// A known conflicting pair of synthetic TSan events, without triggering actual UB.
// This test must run by itself. A working sanitizer aborts with its configured exit code.
#[cfg(target_os = "linux")]
#[test]
#[ignore]
fn audit_tsan_positive_control() {
    unsafe extern "C" {
        fn __tsan_write8(addr: *const u64);
    }
    let probe = Box::new(std::hint::black_box(1_u64));
    use core::sync::atomic::{AtomicUsize, Ordering::Relaxed};
    let ready = AtomicUsize::new(0);
    let done = AtomicUsize::new(0);
    std::thread::scope(|scope| {
        for _ in 0..2 {
            scope.spawn(|| {
                // SAFETY: The hook records a diagnostic event for a live address.
                // It does not perform an actual conflicting write to the object.
                ready.fetch_add(1, Relaxed);
                while ready.load(Relaxed) < 2 {
                    core::hint::spin_loop();
                }
                unsafe { __tsan_write8(&*probe); }
                done.fetch_add(1, Relaxed);
                while done.load(Relaxed) < 2 {
                    core::hint::spin_loop();
                }
            });
        }
    });
    panic!("TSan failed to report its synthetic conflict");
}
