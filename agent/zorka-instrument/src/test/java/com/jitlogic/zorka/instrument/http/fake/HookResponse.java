package com.jitlogic.zorka.instrument.http.fake;

/**
 * A fake response that runs a hook when the RETURN or ERROR chain reads its status: a chain-level test's way to act
 * on the request thread while the request is open (between the begin point's ENTER and ON_SUBMIT).
 */
public class HookResponse extends FakeServletResponse {

    private final Runnable hook;

    public HookResponse(int status, Runnable hook) {
        super(status);
        this.hook = hook;
    }

    @Override
    public int getStatus() {
        if (hook != null) {
            hook.run();
        }
        return super.getStatus();
    }
}
