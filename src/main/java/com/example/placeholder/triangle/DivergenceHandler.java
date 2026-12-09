package com.example.placeholder.triangle;

import java.util.List;

/**
 * Callback invoked by a differential mesher when the primary implementation diverges from the reference: the primary
 * produced an invalid mesh, or a valid one that is not the reference's output. Lets callers choose shadow behaviour -
 * log and continue - or strict behaviour - throw - during a migration.
 */
@FunctionalInterface
public interface DivergenceHandler {

    /**
     * Called when the primary mesh fails contract validation.
     *
     * @param input the input both meshers were given
     * @param primaryViolations contract violations of the primary mesh (non-empty)
     * @param referenceViolations contract violations of the reference mesh
     */
    void onContractDivergence(
            TriangleMesherInput input, List<String> primaryViolations, List<String> referenceViolations);

    /**
     * Called when the primary mesh is valid but its output is not the reference's, value for value and in the same
     * order. Does nothing unless overridden.
     *
     * @param input the input both meshers were given
     * @param differences the first difference in each field that differs (non-empty)
     */
    default void onOutputDivergence(TriangleMesherInput input, List<String> differences) {}
}
