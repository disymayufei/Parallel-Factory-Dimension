    private static final java.util.Set<Long> active = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static java.util.concurrent.CyclicBarrier ready;
    private static int cohorts;

    public static void main(String[] args) throws Exception {
        Path binary = Path.of(args[0]).toRealPath();
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(binary)));
        if (!digest.equals(args[1])) {
            throw new IllegalArgumentException("Unexpected library " + digest);
        }
        System.load(binary.toString());
        int callers = Integer.parseInt(args[2]);
        int ticks = Integer.parseInt(args[3]);
        int repeats = Integer.parseInt(args[4]);
        List<Plan> cases = Arrays.stream(args[5].split(",")).map(label ->
                MATRIX.stream().filter(p -> p.label.equals(label)).findFirst().orElseThrow()).toList();
        if (cases.size() % callers != 0) {
            throw new IllegalArgumentException("Unbalanced cohorts");
        }
        System.out.printf("ENGINE %s %s cpus=%d pool=%s java=%s callers=%d%n", binary.getFileName(), digest,
                Runtime.getRuntime().availableProcessors(), System.getenv("RAYON_NUM_THREADS"), Runtime.version(), callers);
        ready = new java.util.concurrent.CyclicBarrier(callers, () -> {
            if (active.size() != callers) {
                throw new AssertionError("Expected " + callers + " live scenes, found " + active.size());
            }
            cohorts++;
        });
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(callers)) {
            for (int round = 0; round < repeats; round++) {
                int iteration = round;
                for (int i = 0; i < cases.size(); i += callers) {
                    var futures = new ArrayList<java.util.concurrent.Future<Void>>();
                    for (int n = 0; n < callers; n++) {
                        Plan plan = cases.get((round + i + n) % cases.size());
                        futures.add(executor.submit(() -> {
                            measure(plan, iteration, 6, ticks, true);
                            return null;
                        }));
                    }
                    for (var future : futures) {
                        future.get(130, java.util.concurrent.TimeUnit.SECONDS);
                    }
                    if (!active.isEmpty()) {
                        throw new AssertionError("Scene leak " + active);
                    }
                }
            }
        }
        if (cohorts * callers != repeats * cases.size()) {
            throw new AssertionError("Incomplete runs");
        }
        System.out.println("COMPLETED cohorts=" + cohorts + " live=" + active.size());
    }
}
