package org.apache.cxf.binding.soap;

import com.jitlogic.zorka.instrument.apache.fake.FakeCxfMessage;

/** Stand-in for CXF's {@code SoapMessage}: {@code CxfModule} recognizes the message kind by this class name. */
public class SoapMessage extends FakeCxfMessage {
}
