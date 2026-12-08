package my.um.fop.connector;

import my.um.fop.exception.EntityNotFoundException;

/** The fixed set of mock connectors, in display order: MAYBANK, CIMB, PBB, RHB, HLB, AMBANK, TNG, BOOST, SHOPEEPAY, GXBANK, BOOSTBANK, AEON, RYT. */
public final class ConnectorDirectory {
    private static final BankConnector[] ALL = {new MaybankConnector(), new CimbConnector(),
        new PublicBankConnector(), new RhbConnector(), new HongLeongConnector(), new AmBankConnector(),
        new TngConnector(), new BoostConnector(), new ShopeePayConnector(), new GxBankConnector(),
        new BoostBankConnector(), new AeonBankConnector(), new RytBankConnector()};

    private ConnectorDirectory() {}

    public static int count() { return ALL.length; }

    public static BankConnector at(int i) { return ALL[i]; }

    public static BankConnector require(String code) {
        String wanted = code == null ? "" : code.trim();
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].code().equals(wanted)) return ALL[i];
        }
        throw new EntityNotFoundException("Unknown provider: " + code);
    }
}
