package fi.alavesa.repo.bbmodel;

/** Test access to the shipped model from other packages. */
public final class DefaultModelAccess {

    private DefaultModelAccess() { }

    public static BbModel load() throws Exception { return DefaultModelTest.load(); }
}
