package com.example.placeholder.triangle.natives;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;

/**
 * Checks each library the natives build makes: its files are there, and its DLL triangulates through triangle.h's C
 * interface. The build passes the directory of the libraries in the system property {@code triangle.natives.dir}.
 */
class NativeLibrariesTest {

    private static final File NATIVES_DIR = new File(System.getProperty("triangle.natives.dir"));

    @ParameterizedTest
    @ValueSource(strings = {"c-original", "c-light", "rust"})
    void buildsTheDllTheStaticLibraryAndTheHeader(String backend) {
        File dir = new File(NATIVES_DIR, backend);

        assertThat(dir.list()).containsExactlyInAnyOrder(
                "triangle-" + backend + ".dll", "triangle-" + backend + ".lib", "triangle.h");
    }

    @ParameterizedTest
    @ValueSource(strings = {"c-original", "c-light", "rust"})
    void triangulatesThroughTheCInterface(String backend) {
        File dll = new File(NATIVES_DIR, backend + File.separator + "triangle-" + backend + ".dll");
        NativeLibrary library = NativeLibrary.getInstance(dll.getAbsolutePath());
        try {
            Function triangulate = library.getFunction("triangulate");
            Function trifree = library.getFunction("trifree");

            /* A square with a point inside: four triangles. Each library's triangulate returns 0, TRIANGLE_OK or
            Rust's TRI_OK, on success. */
            double[] points = {0, 0, 1, 0, 1, 1, 0, 1, 0.5, 0.4};
            try (Memory pointlist = new Memory((long) points.length * Double.BYTES)) {
                pointlist.write(0, points, 0, points.length);
                TriangulateIO in = new TriangulateIO();
                in.pointlist = pointlist;
                in.numberofpoints = points.length / 2;
                TriangulateIO out = new TriangulateIO();

                int status = triangulate.invokeInt(new Object[] {"zQ", in, out, null});
                out.read();

                assertThat(status).isZero();
                assertThat(out.numberofpoints).isEqualTo(5);
                assertThat(out.numberoftriangles).isEqualTo(4);
                assertThat(out.numberofcorners).isEqualTo(3);
                assertThat(out.trianglelist).isNotNull();
                assertThat(out.trianglelist.getIntArray(0, 12)).containsOnly(0, 1, 2, 3, 4);

                for (Pointer array : new Pointer[] {out.pointlist, out.pointmarkerlist, out.trianglelist}) {
                    if (array != null) {
                        trifree.invokeVoid(new Object[] {array});
                    }
                }
            }
        } finally {
            library.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"c-original", "c-light", "rust"})
    void describesAnErrorStatus(String backend) {
        File dll = new File(NATIVES_DIR, backend + File.separator + "triangle-" + backend + ".dll");
        NativeLibrary library = NativeLibrary.getInstance(dll.getAbsolutePath());
        try {
            /* 1 is an error in every library: C original's only one, and the first of the others. */
            String description = library.getFunction("tristrerror").invokeString(new Object[] {1}, false);

            assertThat(description).isNotEmpty().isNotEqualTo("success");
        } finally {
            library.close();
        }
    }

    /** {@code struct triangulateio} from triangle.h, the same in all three libraries. */
    @Structure.FieldOrder({
        "pointlist", "pointattributelist", "pointmarkerlist", "numberofpoints", "numberofpointattributes",
        "trianglelist", "triangleattributelist", "trianglearealist", "neighborlist", "numberoftriangles",
        "numberofcorners", "numberoftriangleattributes", "segmentlist", "segmentmarkerlist", "numberofsegments",
        "holelist", "numberofholes", "regionlist", "numberofregions", "edgelist", "edgemarkerlist", "normlist",
        "numberofedges"
    })
    public static class TriangulateIO extends Structure {
        public Pointer pointlist;
        public Pointer pointattributelist;
        public Pointer pointmarkerlist;
        public int numberofpoints;
        public int numberofpointattributes;
        public Pointer trianglelist;
        public Pointer triangleattributelist;
        public Pointer trianglearealist;
        public Pointer neighborlist;
        public int numberoftriangles;
        public int numberofcorners;
        public int numberoftriangleattributes;
        public Pointer segmentlist;
        public Pointer segmentmarkerlist;
        public int numberofsegments;
        public Pointer holelist;
        public int numberofholes;
        public Pointer regionlist;
        public int numberofregions;
        public Pointer edgelist;
        public Pointer edgemarkerlist;
        public Pointer normlist;
        public int numberofedges;
    }
}
