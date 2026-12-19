package com.jitlogic.zorka.core.integ.zabbix;

/**
 * Result of an active item the agent cannot provide (unknown or malformed key, failed evaluation). Its value is
 * the error message and it carries {@code "state":1}, as zabbix_agentd sends it in {@code agent data}. A subclass,
 * because the JSON writer writes every getter of the runtime class and a normal result has no state.
 */
public class ActiveCheckNotSupported extends ActiveCheckResult {

	/** Zabbix ITEM_STATE_NOTSUPPORTED (private: the JSON writer would write a public constant too) */
	private static final int STATE_NOT_SUPPORTED = 1;

	public ActiveCheckNotSupported(String host, String key, String message, long clock) {
		setHost(host);
		setKey(key);
		setValue(message);
		setLastlogsize(0);
		setClock(clock);
	}

	public int getState() {
		return STATE_NOT_SUPPORTED;
	}

	@Override
	public String toString() {
		return "{host=" + getHost() + ", key=" + key + ", not supported: " + getValue() + ", clock=" + getClock() + "}";
	}
}
