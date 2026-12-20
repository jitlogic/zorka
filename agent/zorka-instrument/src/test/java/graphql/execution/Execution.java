package graphql.execution;

import graphql.ExecutionInput;
import graphql.language.OperationDefinition;

import java.util.Locale;

/** Fake of GraphQL Java's execution: the public entry calls the private {@code executeOperation}. */
public class Execution {

    public void execute(ExecutionContext ctx, Object root) {
        ExecutionInput.Script s = ctx.getExecutionInput().script();
        OperationDefinition.Operation type = OperationDefinition.Operation.valueOf(s.operation.toUpperCase(Locale.ROOT));
        executeOperation(ctx, root, s.hostileOperation ? new OperationDefinition(s.name, type) {
            @Override
            public String getName() {
                throw new IllegalStateException("hostile getName");
            }

            @Override
            public Operation getOperation() {
                throw new IllegalStateException("hostile getOperation");
            }
        } : new OperationDefinition(s.name, type));
    }

    private void executeOperation(ExecutionContext ctx, Object root, OperationDefinition op) {
        Runnable fetcher = ctx.getExecutionInput().script().fetcher;
        if (fetcher != null) {
            fetcher.run();
        }
    }
}
