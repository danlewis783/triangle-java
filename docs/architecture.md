# Architecture

The map of the library: what the pieces are, which invariants hold them
together, and where to look when something misbehaves.

The pure-Java mesher is a port of Triangle that produces native Triangle's
mesh exactly. It replaced an earlier mesher of this project's own (Bowyer–Watson
construction and Ruppert refinement), which produced a different valid mesh.
[refinement-performance.md](refinement-performance.md) and
[refinement-small-features.md](refinement-small-features.md) record how that
earlier mesher was made fast and made to terminate; the classes they name are
gone.

## The public API

One interface, one factory, flat DTOs:

- `TriangleMesher.mesh(TriangleMesherInput) -> TriangleMesherOutput` — the
  whole consumer surface. The DTOs are Triangle-style flat parallel arrays;
  prefer `TriangleMesherInput.builder()`, which derives every count so the
  count/array mismatches the input contract rejects cannot be constructed.
- `TriangleMeshers` — the factory: `javaMesher()` (the Java port of Triangle),
  `java25Mesher()` (the same port in Java 25's language features), `jnaMesher()`, `jniMesher()`, and `swigMesher()` (the JNA, JNI, and SWIG
  bindings to native Triangle; `jnaMesher(Path)` loads another build of it),
  `ffmMesher(Path)` (the FFM binding, on Java 25, to a build loaded by path),
  and the decorators `validating(...)`,
  `differential(primary, reference, ...)`, `comparing(...)`, and
  `capturing(...)`.
- `contract.InputValidator` / `contract.MeshValidator` — the two contracts
  (see below); `contract.MeshComparison` compares two outputs, either as
  meshes (`compare`, ignoring order) or as arrays (`identical`).
- `io.TrianglePoly` — the input DTO as a Triangle `.poly` file, which native
  Triangle's program reads as is; every capture and regression fixture is one.

Everything else lives in `impl` and may change freely: the decorators and
failure capture in `impl` itself, the pure-Java meshers in `impl.java` and
`impl.java25`, and the bindings to native Triangle in `impl.jna`, `impl.jni`, `impl.swig`, and
`impl.ffm`.

Each implementation is its own subproject and artifact: `ports/java8`,
`ports/java25`, `bindings/jna`, `bindings/jni`, `bindings/swig`, and
`bindings/ffm` (`ports/java25` and `bindings/ffm` need Java 25 rather than 8). The rest of the API,
`impl` itself included, is in `api`, which they depend on; `TriangleMeshers`
finds each implementation's class on the classpath. The tests that compare
meshers with each other, and the benchmarks, are in `matrix`; the inputs and
golden meshes they share are in `fixtures`.

## The pure-Java mesher

`impl.java` is Triangle 1.6, reduced to a library, translated into Java from
the Rust port of the same reduced Triangle. Each class is one module of the
Rust port, and each method keeps the name of the C function it translates, so
the code can be read side by side with `triangle.c`. It is a modified version
of Triangle and is under Triangle's terms (see
[`TRIANGLE_LICENSE.txt`](../TRIANGLE_LICENSE.txt)).

`JavaTriangleMesher` adapts it to `TriangleMesher` the way the native bindings
adapt the C library: `InputValidator` first, then the switches
`NativeTriangle` builds for every binding, then `Triangle.triangulate`, whose
output arrays are mapped onto the output DTO. A `TriangleException` (Triangle's
status codes, 1–9) becomes an `IllegalStateException` that names the status
and the switches, and the input is captured like any other failure.

`Triangle.triangulate(switches, input)` runs the C library's steps:

1. **Input** (`Io.validate`, `Io.transfernodes`) — what the switches will
   read is checked; the vertices are copied into the mesh.
2. **Delaunay triangulation** (`DivConq`) — divide and conquer with
   alternating cuts. The halves of each cut are triangulated on separate
   threads, each in its own run of the triangle array, so every triangle gets
   the index the C library gives it. The vertices are put in the order the C
   library's sort leaves them in by selection, without that sort; the sort is
   gone through on another thread, on ranks, only for the state of the random
   number generator, which point location reads later.
3. **Segments** (`Segments`, `Locate`, `Transform`) — each segment is
   inserted by flipping, splitting where segments cross.
4. **Holes and regions** (`Carve`) — holes and concavities are carved, and
   regional attributes and area bounds spread.
5. **Refinement** (`Refine`, `QualityTest`, `Circumcenter`, `Transform`) —
   encroached subsegments are split and bad triangles get off-centre Steiner
   points, from Triangle's queues of bad triangles, on one thread: every
   insertion depends on the one before.
6. **Output** (`Io.output`) — the vertices, triangles, segments, and
   neighbours are written to new arrays, several pieces at once once the mesh
   is large enough.

`impl.java25` (`ports/java25`) is the same port rewritten in the language
features of Java 9 to 25, class for class and method for method. Records carry
what the Java 8 port keeps in mutable objects and `int[1]` holders (the input,
the output, the switches, a point location's result, a circumcentre, the
vertex arrangement); the C library's result codes are enums that exhaustive
switches take apart; the pools, the sort keys, and the pending random seed are
sealed hierarchies. The arithmetic, the allocation and traversal order, and
the threads' division of the work are the Java 8 port's, so it gives the same
mesh, and `Java25ExactMatchTest` holds it to native Triangle as
`ExactMatchTest` holds the Java 8 port.

`Mesh` holds the mesh in arrays indexed by slot: six `int`s per triangle
(three neighbour links, three corners), subsegment links, area bounds,
attributes, and the vertices' coordinates, markers, and types. A link is an
`int` holding `(slot << 2) | orientation`, which plays the part of the C
library's tagged pointers. The pools hand out and recycle slots in exactly the
order the C library's block allocator hands out memory, and traversals visit
them in the order the C library visits its blocks, because the numbering of
the output depends on both.

### Why the mesh is the native mesh

Everything that decides the mesh is the C library's, step for step:

- **Arithmetic.** The same floating-point operations in the same order.
  HotSpot computes `double`s in IEEE double precision on x86-64, as 64-bit
  MSVC does, and the source contains no fused multiply-adds. `Predicates` is
  Shewchuk's adaptive exact arithmetic, as in `triangle.c`, not the
  `BigDecimal` predicates of the contract package, because refinement uses the
  values of the determinants and not only their signs.
- **The cosine.** The angle bound goes through `cos`. `StrictMath.cos` gives
  the bits MSVC's `cos` gives for 20° and 33°, the consumer's bounds
  (`BehaviorTest` pins them). Over 0–60° in steps of 0.01° the two differ by
  one unit in the last place at 217 of 6,001 angles; at those a mesh can
  differ.
- **Allocation and traversal order**, as above.
- **Random numbers.** Point location draws from the C library's linear
  congruential generator; the state is replayed exactly, including the draws
  of the sort the triangulation no longer runs.
- **Threads change nothing.** Work runs in parallel only where each thread
  writes slots fixed in advance.

`ExactMatchTest` (in the `impl.jna` test package of `matrix`) holds the port
to this: it meshes several thousand inputs — random clouds, star and lattice
PSLGs, duplicates, the regression fixtures, and three large cases, under more
than forty switch strings — through the port and through native Triangle by
JNA, and requires the same status, and on success the same counts and every
output array bit for bit. It runs each case again with the grain lowered and 2 to 16
threads, so the parallel paths run on small inputs too. `Java25ExactMatchTest`,
in `matrix`'s `java25Test` suite, does the same for the Java 25 port, on
Java 25.

## The contracts (how correctness is defined)

- **Input contract** (`InputValidator`): counts agree with arrays, coordinates
  finite, no duplicate points, segment endpoints in range, no self-loops or
  duplicate segments, angle bound satisfiable.
- **Output contract** (`MeshValidator`): manifold topology with consistent
  orientation, neighbour-slot semantics, constrained-Delaunay empty-circle on
  non-segment edges, segments present as edge chains covering the input
  segments, holes empty, region attributes constant per region, quality bound
  met — except triangles wedged on a concentric shell across a small input
  angle (Triangle's Miller–Pav–Walkington exemption).

The output contract is what any mesher must meet. Between the Java mesher and
the native bindings the bar is identity: `DifferentialTriangleMesher` reports
a primary mesh that violates the contract, and also one that is valid but not
the reference's output value for value (`DivergenceHandler.onOutputDivergence`,
which the strict handler turns into an exception).

## When something fails

- Every failure path — invalid input, contract violation, a Triangle error
  status, unexpected pipeline error — **dumps the input as a `.poly` file and
  names the file in the exception message** (`[input captured: ...]`). On by
  default; disable with `-Dtriangle.captureFailures=false`, direct with
  `-Dtriangle.captureDir=...`. That file is a ready-made regression fixture:
  drop it in `fixtures/src/main/resources/regression/` and on every test run
  it is meshed by the Java mesher, compared with native Triangle, and
  contract-validated (see the README there for the case history).
- To capture *every* case, not just failures:
  `TriangleMeshers.capturing(mesher, "name")` with
  `-Dtriangle.captureCases=true` writes each call's input as a `.poly`
  file before meshing.
- To find the first case where the port and native Triangle part ways,
  `./gradlew exactTest -PexactFilter=<text>` runs only the `ExactMatchTest`
  cases whose name contains the text.
- Exploration harnesses: `./gradlew bench` (java-vs-JNA wall clock over
  synthetic suites or a directory of captured `.poly` inputs), `./gradlew jmh`
  (statistically rigorous sweep of the Java mesher and all three bindings on
  Java 8, saved to `matrix/build/jmh.json`; `./gradlew jmh25` and
  `./gradlew bench25` run on Java 25 with the Java 25 port as well), `./gradlew profile --args="<scenario> <s>"`
  (JFR recording of the pure-Java mesher; inspect with `jfr view hot-methods`).

## Performance posture

Measured with JMH on Java 8 and six cores (2 forks), against the JNA binding to
the current native Triangle, both behind the same input validation
(2026-12-08):

| Scenario | Java | Native | Ratio |
| --- | ---: | ---: | ---: |
| `cdt-1k`: 1,000 random points in a square | 0.85 ms | 0.52 ms | 1.62 |
| `cdt-10k` | 5.6 ms | 5.9 ms | 0.94 |
| `cdt-50k` | 20 ms | 34 ms | 0.59 |
| `cdt-500k` | 176 ms | 430 ms | 0.41 |
| `cdt-grid-50k`: a 224 × 224 lattice | 20 ms | 40 ms | 0.50 |
| `qual-a1e-3`: refinement by area, ~1,500 triangles | 1.36 ms | 0.85 ms | 1.60 |
| `qual-a1e-4`: ~15,000 triangles | 13.8 ms | 9.5 ms | 1.44 |
| `qual-a1e-5`: ~150,000 triangles | 193 ms | 153 ms | 1.26 |
| `qual-a1e-6`: ~1,500,000 triangles | 2.27 s | 1.75 s | 1.30 |
| `ref-hole-q33`: the captured fine-hole case | 2.38 ms | 1.53 ms | 1.55 |
| `ref-circle-q33`: a 256-gon | 1.33 ms | 0.85 ms | 1.56 |
| `ref-rings-q33`: a thin annulus | 9.4 ms | 4.2 ms | 2.22 |

Triangulation is faster than native from about 10,000 points on, because it
runs on several threads and the C library runs on one. Smaller inputs run on
one thread, and the 1,000-point case takes 1.6× native's time, a fixed cost
per call that has not been looked into. Refinement runs on one thread in both
and takes the Java port 1.3× native's time on large meshes and up to 2.2× on
the small captured cases. On Java 21 or 25 it is 7–25% faster than on Java 8. The
Rust port, with the same mesh layout, refines in about 0.86× native's time, so
the rest of the gap is the JIT's code rather than the algorithm.

The Java 25 port, measured with `jmh25` against the Java 8 port on the same
Java 25 JVM, and against the Java 8 port on Java 8 (`jmh`), in ms per mesh,
with JMH's 99.9% error (2026-12-09; the rows marked * ran again with 4 forks, 5
warmup and 10 measurement iterations, after the default run was noisy):

| Scenario | Java 8 port, Java 8 | Java 8 port, Java 25 | Java 25 port, Java 25 | 25 / 8 on Java 25 |
| --- | ---: | ---: | ---: | ---: |
| `cdt-1k` | 0.85 ±7% | 0.76 ±2% | 0.79 ±2% | 1.04 |
| `cdt-10k`* | 5.34 ±0% | 5.06 ±3% | 4.92 ±2% | 0.97 |
| `cdt-50k`* | 17.4 ±1% | 16.3 ±5% | 15.8 ±5% | 0.97 |
| `cdt-500k`* | 164 ±2% | 151 ±3% | 159 ±5% | 1.05 |
| `cdt-grid-50k`* | 20.1 ±1% | 17.9 ±2% | 17.9 ±7% | 1.00 |
| `qual-a1e-2` | 0.13 ±2% | 0.11 ±2% | 0.11 ±2% | 0.96 |
| `qual-a1e-3` | 1.38 ±4% | 1.32 ±1% | 1.30 ±1% | 0.98 |
| `qual-a1e-4` | 13.4 ±2% | 13.5 ±2% | 13.5 ±9% | 1.00 |
| `qual-a1e-5`* | 197 ±4% | 177 ±1% | 175 ±2% | 0.99 |
| `qual-a1e-6` | 2231 ±5% | 1980 ±3% | 1999 ±7% | 1.01 |
| `qual-200k-q30`* | 619 ±4% | 558 ±4% | 534 ±0% | 0.96 |
| `ref-hole-q33`* | 2.48 ±3% | 2.33 ±1% | 2.36 ±2% | 1.01 |
| `ref-circle-q33` | 1.32 ±2% | 1.33 ±2% | 1.39 ±5% | 1.04 |
| `ref-rings-q33`* | 8.89 ±4% | 6.94 ±1% | 7.03 ±1% | 1.01 |

On the same JVM the ports are equally fast: every ratio is within 5% of 1, and
their geometric mean is 1.00. The records the Java 25 port returns from
point location and the circumcentre computation cost nothing measurable. What
Java 25 gains over Java 8 is the JVM's: about 9% on the geometric mean,
for either port.

The JMH sweep and the bench suites are the regression guard; the profile task
records non-safepoint debug information, so its samples land on the lines that
ran.
