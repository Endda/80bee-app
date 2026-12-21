// SPDX-License-Identifier: GPL-3.0-or-later OR Apache-2.0

package io.github.muntashirakon.adb;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AdbProtocolTest {
    @Test
    public void clampPeerMaxData_keepsPeerValueWithinAllocatableRange() {
        assertEquals(1, AdbProtocol.clampPeerMaxData(Integer.MIN_VALUE));
        assertEquals(1, AdbProtocol.clampPeerMaxData(0));
        assertEquals(AdbProtocol.MAX_PAYLOAD_V2, AdbProtocol.clampPeerMaxData(AdbProtocol.MAX_PAYLOAD_V2));
        assertEquals(AdbProtocol.MAX_PAYLOAD_V3, AdbProtocol.clampPeerMaxData(Integer.MAX_VALUE));
    }
}
