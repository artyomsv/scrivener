package docvault.gateway;

import java.math.BigInteger;
import java.net.InetAddress;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A network such as 192.0.2.0/24, or one with IPv6 addresses. */
record Subnet(InetAddress network, int prefix) {

    private static final Pattern FORM = Pattern.compile("([0-9A-Fa-f.:]+)/([0-9]{1,3})");

    /** Never asks a name server, because it takes only an address. */
    static Subnet parse(String text) {
        Matcher form = FORM.matcher(text);
        if (!form.matches()) {
            throw new IllegalArgumentException("Not a subnet");
        }
        InetAddress network = InetAddress.ofLiteral(form.group(1));
        int prefix = Integer.parseInt(form.group(2));
        if (prefix > bits(network)) {
            throw new IllegalArgumentException("Not a subnet");
        }
        return new Subnet(network, prefix);
    }

    /**
     * The one address in this network. With none or two we do not know where the sandbox is, and to
     * listen everywhere would open this gateway to the gateways of other units.
     */
    InetAddress ownAddress(List<InetAddress> own) throws StartRefusedException {
        List<InetAddress> inside = own.stream().filter(this::contains).toList();
        if (inside.size() != 1) {
            throw new StartRefusedException(StartValues.LISTEN_SUBNET);
        }
        return inside.getFirst();
    }

    private boolean contains(InetAddress address) {
        int bits = bits(network);
        return bits(address) == bits
                && number(address)
                        .xor(number(network))
                        .shiftRight(bits - prefix)
                        .equals(BigInteger.ZERO);
    }

    private static int bits(InetAddress address) {
        return address.getAddress().length * Byte.SIZE;
    }

    private static BigInteger number(InetAddress address) {
        return new BigInteger(1, address.getAddress());
    }
}
