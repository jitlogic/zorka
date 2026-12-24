package org.springframework.data.redis.listener.adapter;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Fake: calls a method of the delegate with the body and the channel or pattern; keeps its errors to itself. */
public class MessageListenerAdapter implements MessageListener {

    private volatile Object delegate;
    private String defaultListenerMethod = "handleMessage";
    /** What the library writes to its log. */
    public volatile Throwable logged;

    /** The adapter is its own delegate. */
    public MessageListenerAdapter() {
        this.delegate = this;
    }

    public MessageListenerAdapter(Object delegate) {
        this.delegate = delegate;
    }

    public MessageListenerAdapter(Object delegate, String defaultListenerMethod) {
        this(delegate);
        this.defaultListenerMethod = defaultListenerMethod;
    }

    public Object getDelegate() {
        return delegate;
    }

    protected String getDefaultListenerMethod() {
        return defaultListenerMethod;
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            if (delegate != this && delegate instanceof MessageListener) {
                ((MessageListener) delegate).onMessage(message, pattern);
                return;
            }
            invokeListenerMethod(defaultListenerMethod, new Object[] {new String(message.getBody()),
                new String(pattern != null ? pattern : message.getChannel())});
        } catch (Throwable e) {
            handleListenerException(e);
        }
    }

    protected void handleListenerException(Throwable e) {
        logged = e;
    }

    protected void invokeListenerMethod(String name, Object[] arguments) {
        try {
            Method method = delegate.getClass().getMethod(name, String.class, String.class);
            method.invoke(delegate, arguments);
        } catch (InvocationTargetException e) {
            throw new RedisListenerExecutionFailedException("Listener method '" + name + "' threw exception",
                e.getTargetException());
        } catch (Throwable e) {
            throw new RedisListenerExecutionFailedException("Failed to invoke target method '" + name
                + "' with arguments " + Arrays.toString(arguments), e);
        }
    }
}
