package com.example.placeholder.triangle.impl;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.MeshComparison;
import com.example.placeholder.triangle.contract.MeshValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Runs both meshers sequentially on the same input and returns the primary mesh.
 * Reports contract violations from either mesher, or differences between valid
 * meshes after normalizing node, element, segment and corner ordering.
 */
public final class ComparingTriangleMesher implements TriangleMesher {

    private final TriangleMesher primary;
    private final TriangleMesher reference;
    private final Consumer<List<String>> differencesHandler;

    public ComparingTriangleMesher(TriangleMesher primary, TriangleMesher reference,
                                   Consumer<List<String>> differencesHandler) {
        this.primary = Objects.requireNonNull(primary, "primary");
        this.reference = Objects.requireNonNull(reference, "reference");
        this.differencesHandler = Objects.requireNonNull(differencesHandler, "differencesHandler");
    }

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        TriangleMesherOutput primaryOutput = primary.mesh(input);
        TriangleMesherOutput referenceOutput = reference.mesh(input);
        List<String> primaryViolations = MeshValidator.validate(primaryOutput, input);
        List<String> referenceViolations = MeshValidator.validate(referenceOutput, input);
        List<String> differences = new ArrayList<>();
        for (String violation : primaryViolations) {
            differences.add("primary contract: " + violation);
        }
        for (String violation : referenceViolations) {
            differences.add("reference contract: " + violation);
        }
        if (differences.isEmpty()) {
            differences.addAll(MeshComparison.compare(primaryOutput, referenceOutput));
        }
        if (!differences.isEmpty()) {
            try {
                differencesHandler.accept(differences);
            } catch (RuntimeException e) {
                throw FailureCapture.annotate(input, e);
            }
        }
        return primaryOutput;
    }
}
