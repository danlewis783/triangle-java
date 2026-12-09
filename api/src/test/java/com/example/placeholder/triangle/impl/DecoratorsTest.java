package com.example.placeholder.triangle.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.placeholder.triangle.DivergenceHandler;
import com.example.placeholder.triangle.MeshContractException;
import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import com.example.placeholder.triangle.contract.ScenarioFixtures;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** Tests the validating and differential decorators and the factory. */
class DecoratorsTest {

    private final TriangleMesherInput validInput = ScenarioFixtures.byName("pslg_square").input;

    /** A mesher that returns a structurally invalid mesh (out-of-range corner). */
    private static final TriangleMesher BAD =
            input -> {
                TriangleMesherOutput o = new TriangleMesherOutput();
                o.numberOfPoints = 3;
                o.pointList = new double[] {0, 0, 1, 0, 0, 1};
                o.numberOfTriangles = 1;
                o.triangleList = new int[] {0, 1, 99}; /* 99 is out of range */
                o.neighborList = new int[] {-1, -1, -1};
                o.numberOfSegments = 0;
                o.segmentList = new int[0];
                return o;
            };

    @Test
    void validatingPassesAValidMeshThrough() {
        TriangleMesher m = TriangleMeshers.validating(TriangleMeshers.jnaMesher());
        assertThat(m.mesh(validInput).numberOfTriangles).isGreaterThan(0);
    }

    @Test
    void validatingThrowsOnAnInvalidMesh() {
        TriangleMesher m = TriangleMeshers.validating(BAD);
        assertThatThrownBy(() -> m.mesh(validInput)).isInstanceOf(MeshContractException.class);
    }

    @Test
    void differentialReturnsPrimaryWhenBothValid() {
        TriangleMesher m = TriangleMeshers.differential(TriangleMeshers.jnaMesher(), TriangleMeshers.jnaMesher());
        assertThat(m.mesh(validInput).numberOfTriangles).isGreaterThan(0);
    }

    @Test
    void differentialThrowsStrictlyWhenPrimaryDiverges() {
        TriangleMesher m = TriangleMeshers.differential(BAD, TriangleMeshers.jnaMesher());
        assertThatThrownBy(() -> m.mesh(validInput)).isInstanceOf(MeshContractException.class);
    }

    @Test
    void differentialNotifiesHandlerAndReturnsPrimaryInShadowMode() {
        List<String> captured = new ArrayList<>();
        DivergenceHandler shadow = (in, primaryViolations, refViolations) -> captured.addAll(primaryViolations);

        TriangleMesher m = TriangleMeshers.differential(BAD, TriangleMeshers.jnaMesher(), shadow);
        TriangleMesherOutput out = m.mesh(validInput);

        assertThat(captured).as("primary violations were reported").isNotEmpty();
        assertThat(out.triangleList).as("returns the primary (under-test) output").containsExactly(0, 1, 99);
    }

    @Test
    void differentialThrowsStrictlyWhenAValidPrimaryIsNotTheReference() {
        TriangleMesher m =
                TriangleMeshers.differential(rotated(TriangleMeshers.jnaMesher()), TriangleMeshers.jnaMesher());
        assertThatThrownBy(() -> m.mesh(validInput))
                .isInstanceOf(MeshContractException.class)
                .hasMessageContaining("differs from the reference");
    }

    @Test
    void differentialReportsOutputDivergenceOnlyToHandlersThatAskForIt() {
        TriangleMesher primary = rotated(TriangleMeshers.jnaMesher());
        List<String> contract = new ArrayList<>();
        TriangleMeshers.differential(primary, TriangleMeshers.jnaMesher(), (in, p, r) -> contract.addAll(p))
                .mesh(validInput);
        assertThat(contract).as("a valid primary is no contract divergence").isEmpty();

        List<String> output = new ArrayList<>();
        DivergenceHandler listening = new DivergenceHandler() {
            @Override
            public void onContractDivergence(TriangleMesherInput in, List<String> p, List<String> r) {
                output.add("contract");
            }

            @Override
            public void onOutputDivergence(TriangleMesherInput in, List<String> differences) {
                output.addAll(differences);
            }
        };
        TriangleMesherOutput out =
                TriangleMeshers.differential(primary, TriangleMeshers.jnaMesher(), listening).mesh(validInput);
        assertThat(output).as("the first difference").first().asString().startsWith("triangleList[0]:");
        assertThat(out.triangleList).as("the primary output").isEqualTo(primary.mesh(validInput).triangleList);
    }

    /**
     * The mesh {@code mesher} makes, with the corners of every triangle rotated one place: the same valid mesh, but
     * not the same output.
     */
    private static TriangleMesher rotated(TriangleMesher mesher) {
        return input -> {
            TriangleMesherOutput o = mesher.mesh(input);
            for (int t = 0; t < o.numberOfTriangles; t++) {
                int[] c = o.triangleList;
                int first = c[3 * t];
                c[3 * t] = c[3 * t + 1];
                c[3 * t + 1] = c[3 * t + 2];
                c[3 * t + 2] = first;
                int[] n = o.neighborList;
                int neighbor = n[3 * t];
                n[3 * t] = n[3 * t + 1];
                n[3 * t + 1] = n[3 * t + 2];
                n[3 * t + 2] = neighbor;
            }
            return o;
        };
    }
}
