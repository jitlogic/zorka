package com.jitlogic.zico.app.cli;

import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

/** The {@code zico} command: the server and the tool commands. */
@Command(name = "zico", mixinStandardHelpOptions = true, versionProvider = VersionProvider.class,
        description = "Zorka trace collector: starts the server, searches a files Store directory, replays Raw Dumps.",
        subcommands = {ServeCommand.class, SearchCommand.class, ShowCommand.class,
            ReplayCommand.class, PasswdCommand.class})
public final class ZicoCommand implements Callable<Integer> {

    @Spec
    CommandSpec spec;

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return 2;
    }
}
