package edu.zju.approval.attachment;

import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

public final class AttachmentTestLauncher {
    private AttachmentTestLauncher() { }
    public static void main(String[] args) {
        var listener = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClass(LocalAttachmentStorageTests.class),
                        DiscoverySelectors.selectClass(AttachmentServiceTests.class),
                        DiscoverySelectors.selectClass(
                                "edu.zju.approval.application.web.ApplicationLifecycleServiceTests")).build();
        var launcher = LauncherFactory.create();
        launcher.registerTestExecutionListeners(listener);
        launcher.execute(request);
        listener.getSummary().printTo(new java.io.PrintWriter(System.out));
        listener.getSummary().printFailuresTo(new java.io.PrintWriter(System.out));
        if (listener.getSummary().getFailures().size() > 0) System.exit(1);
    }
}
