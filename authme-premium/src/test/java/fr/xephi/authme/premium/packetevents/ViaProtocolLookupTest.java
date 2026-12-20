package fr.xephi.authme.premium.packetevents;

import com.viaversion.viaversion.fake.FakeViaHandler;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Test for {@link ViaProtocolLookup}.
 */
class ViaProtocolLookupTest {

    @Test
    void shouldReturnClientProtocolFromViaHandler() {
        // given
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter(),
            new FakeViaHandler(779, 778));

        // when
        OptionalInt protocol = ViaProtocolLookup.clientProtocolVersion(channel);

        // then
        assertThat(protocol, equalTo(OptionalInt.of(779)));
    }

    @Test
    void shouldReturnEmptyWithoutViaHandler() {
        // given
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());

        // when / then
        assertThat(ViaProtocolLookup.clientProtocolVersion(channel), equalTo(OptionalInt.empty()));
    }

    @Test
    void shouldReturnEmptyForNonNettyChannel() {
        // when / then
        assertThat(ViaProtocolLookup.clientProtocolVersion(new Object()), equalTo(OptionalInt.empty()));
    }

    @Test
    void shouldDescribeViaConnection() {
        // given
        EmbeddedChannel channel = new EmbeddedChannel(new FakeViaHandler(779, 778));

        // when / then
        assertThat(ViaProtocolLookup.describe(channel), equalTo("Via client=779, server=778"));
    }
}
