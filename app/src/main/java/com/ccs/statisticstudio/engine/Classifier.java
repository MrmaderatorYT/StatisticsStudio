package com.ccs.statisticstudio.engine;

/** A fitted rule that puts an observation into one of a fixed set of classes. */
public interface Classifier {

    /**
     * The class of one observation.
     *
     * @param x predictor values in the order the model was fitted with
     * @return an index into the model's classes
     */
    int classify(double[] x);
}
