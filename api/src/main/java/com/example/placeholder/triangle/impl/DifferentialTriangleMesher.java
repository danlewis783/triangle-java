package com.example.placeholder.triangle.impl;

import com.example.placeholder.triangle.DivergenceHandler;
import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.MeshComparison;
import com.example.placeholder.triangle.contract.MeshValidator;

import java.util.List;

/**
 * Runs a primary mesher and a reference mesher on the same input, validates the primary against the structural
 * contract, and returns the primary's output. The {@link DivergenceHandler} is notified so the caller can log (shadow
 * mode) or throw (strict mode):
 * <ul>
 *   <li>when the primary's mesh is invalid, through {@link DivergenceHandler#onContractDivergence}, with the
 *       reference's violations for context (normally none for a trusted reference);
 *   <li>when the primary's mesh is valid but not the reference's, value for value and in the same order (see
 *       {@link MeshComparison#identical}), through {@link DivergenceHandler#onOutputDivergence}.
 * </ul>
 * The Java mesher and the native bindings all run Triangle, so they are expected to produce the same output.
 */
public final class DifferentialTriangleMesher implements TriangleMesher {

    private final TriangleMesher primary;
    private final TriangleMesher reference;
    private final DivergenceHandler handler;

    public DifferentialTriangleMesher(TriangleMesher primary, TriangleMesher reference, DivergenceHandler handler) {
        this.primary = primary;
        this.reference = reference;
        this.handler = handler;
    }

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        TriangleMesherOutput primaryOut = primary.mesh(input);
        TriangleMesherOutput referenceOut = reference.mesh(input);

        List<String> primaryViolations = MeshValidator.validate(primaryOut, input);
        if (!primaryViolations.isEmpty()) {
            List<String> referenceViolations = MeshValidator.validate(referenceOut, input);
            try {
                handler.onContractDivergence(input, primaryViolations, referenceViolations);
            } catch (RuntimeException e) {
                throw FailureCapture.annotate(input, e); /* strict mode: dump the repro */
            }
            return primaryOut;
        }
        List<String> differences = MeshComparison.identical(primaryOut, referenceOut);
        if (!differences.isEmpty()) {
            try {
                handler.onOutputDivergence(input, differences);
            } catch (RuntimeException e) {
                throw FailureCapture.annotate(input, e);
            }
        }
        return primaryOut;
    }
}
