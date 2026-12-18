package com.jitlogic.zico.app.cli;

import java.util.concurrent.Callable;
import picocli.CommandLine.Command;

/**
 * Only documents {@code serve} in {@code --help}: {@code ZicoMain.main} starts the server before picocli runs, so
 * reaching this command means the command line was not dispatched by {@code main}.
 */
@Command(name = "serve", mixinStandardHelpOptions = true,
        description = "Start the server (the default). Other arguments pass to it unchanged, e.g. --server.port=8640.")
final class ServeCommand implements Callable<Integer> {

    @Override
    public Integer call() {
        throw new IllegalStateException("serve is started by main, not by this command");
    }
}
