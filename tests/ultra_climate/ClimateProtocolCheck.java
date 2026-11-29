package com.shilapi.xcertplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ClimateProtocolCheck {
    static Map<Object,Object> map(Object... pairs) {
        Map<Object,Object> values = new LinkedHashMap<Object,Object>();
        for (int i = 0; i < pairs.length; i += 2) values.put(pairs[i], pairs[i+1]);
        return values;
    }
    static Map<?,?> message(byte[] body) {
        Map<?,?> envelope = (Map<?,?>)E01ClimateOpack.decode(body);
        equal(0L, envelope.get("pluginID"));
        return (Map<?,?>)E01ClimateOpack.decode((byte[])envelope.get("pluginData"));
    }
    static Map<?,?> ask(E01ClimateProtocol protocol, String command, Object values) {
        byte[] request = E01ClimateOpack.encode(map("command", command, "transactionID", 7L, "values", values));
        Map<?,?> result = message(protocol.receive(E01ClimateOpack.encode(map("pluginID", 0L, "pluginData", request))));
        equal(7L, result.get("transactionID"));
        return result;
    }
    static void equal(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError("expected " + expected + " got " + actual);
    }
    static Map<?,?> characteristics(List<?> accessories) {
        Map<Object,Object> byId = map();
        for (Object a : accessories) for (Object s : (List<?>)((Map<?,?>)a).get("services"))
            for (Object c : (List<?>)((Map<?,?>)s).get("characteristics"))
                byId.put(((Map<?,?>)c).get("iid"), c);
        return byId;
    }
    static E01ClimateSource.Snapshot reading(Double left, Double right, Integer fan, Boolean ac, Boolean power) {
        return new E01ClimateSource.Snapshot(left, right, fan, ac, power, 17.5, 31.5, 0.5, 8);
    }
    static void comfortProfile() {
        Map<String,Object> extras = E01ClimateProtocol.map("autoOn", true, "recircOn", false, "syncOn", true,
                "powerWritable", true, "frontDefrost", false, "rearDefrost", false, "maxAcOn", false,
                "ventMask", 16, "ventModes", Arrays.asList(16, 4, 20, 1, 17, 5, 21),
                "driverSeatHeat", 3, "driverSeatHeatMax", 3, "passengerSeatHeat", 0, "passengerSeatHeatMax", 2,
                "driverSeatVent", 1, "driverSeatVentMax", 3, "passengerSeatVent", 0, "passengerSeatVentMax", 2,
                "acEco", false, "parkingClimateOn", false, "aqsOn", false, "ionOn", false,
                "pmWarningOn", false, "indoorPm25", 12);
        // Generic SDK readings from other trims must not create controls on the BX11.
        extras.putAll(E01ClimateProtocol.map("driverSeatMassage", 0, "driverSeatMassageMax", 3, "ptcHeatOn", true, "rearPanelLocked", false, "rearClimateOn", false,
                "thirdClimateOn", false, "co2Value", 400, "co2ValueSupported", true));
        E01ClimateSource.Snapshot car = new E01ClimateSource.Snapshot(22.0, 24.0, 6, true, true, 17, 32, 0.5, 7, extras);
        List<String> actions = new ArrayList<>();
        E01ClimateProtocol protocol = new E01ClimateProtocol(car, (field, value) -> {
            actions.add(field + "=" + value);
            return !field.equals("aqsOn");
        });
        List<?> accessories = (List<?>)((Map<?,?>)ask(protocol,"configRequest",null).get("values")).get("accessories");
        Map<?,?> items = characteristics(accessories);
        equal(5, accessories.size());
        Map<?,?> settings = null;
        for (Object group : accessories) {
            if (Long.valueOf(1280).equals(((Map<?,?>)group).get("iid"))) settings = (Map<?,?>)group;
        }
        Map<?,?> settingsFields = characteristics(Arrays.asList(settings));
        equal("双区同步", ((Map<?,?>)settingsFields.get(1523L)).get("initialValue"));
        equal(true, ((Map<?,?>)settingsFields.get(1524L)).get("initialValue"));
        equal(true, ((Map<?,?>)settingsFields.get(1524L)).get("writable"));
        java.util.Set<Object> unique = new java.util.HashSet<>();
        for (Object group : accessories) {
            Map<?,?> a = (Map<?,?>)group;
            equal(true, unique.add(a.get("iid")));
            for (Object row : (List<?>)a.get("services")) {
                Map<?,?> service = (Map<?,?>)row;
                equal(true, unique.add(service.get("iid")));
                for (Object control : (List<?>)service.get("characteristics"))
                    equal(true, unique.add(((Map<?,?>)control).get("iid")));
            }
        }
        equal(1L, ((Map<?,?>)items.get(542L)).get("initialValue")); // front is airflow
        equal(2L, ((Map<?,?>)items.get(546L)).get("initialValue")); // rear is electric
        equal(null, items.get(517L)); // OEM has no dedicated MAX defrost command
        equal(3L, ((Map<?,?>)items.get(1026L)).get("maximumValue"));
        equal(2L, ((Map<?,?>)items.get(1030L)).get("maximumValue"));

        Map<?,?> removed = map(538L,false, 1034L,1L, 1038L,2L, 1308L,2L, 1330L,"2", 1424L,false, 1464L,true,
                1474L,true, 1484L,true, 1494L,401L, 1414L,true, 1504L,1L);
        Map<Object,Object> refused = map();
        for (Object id : removed.keySet()) {
            equal(false, items.containsKey(id));
            refused.put(id, -6727L);
        }
        equal(refused, ask(protocol, "registerRequest", new ArrayList<>(removed.keySet())).get("errors"));
        equal(refused, ask(protocol, "writeRequest", removed).get("errors"));
        equal(0, actions.size());
        equal("12 μg/m³", ((Map<?,?>)items.get(1444L)).get("initialValue"));
        Map<?,?> writes = map(514L,false, 516L,true, 528L,true, 530L,false, 1524L,false, 541L,1L, 545L,1L,
                1027L,false, 1026L,0L, 1030L,2L, 1316L,true, 1404L,true, 1434L,true, 1324L,true);
        ask(protocol,"registerRequest",new ArrayList<Object>(writes.keySet()));
        Map<?,?> ack = (Map<?,?>)ask(protocol,"writeRequest",writes).get("errors");
        for (Object id : writes.keySet()) equal(id.equals(1324L) ? -6727L : 0L, ack.get(id));
        for (String action : Arrays.asList("hvacOn=0.0","frontDefrost=1.0","rearDefrost=1.0","syncOn=0.0",
                "recircOn=1.0","autoOn=0.0","maxAcOn=1.0","driverSeatHeat=0.0","passengerSeatHeat=2.0",
                "acEco=1.0",
                "ionOn=1.0","pmWarningOn=1.0","aqsOn=1.0"))
            equal(1, java.util.Collections.frequency(actions,action));
        equal(3L, ((Map<?,?>)ask(protocol,"readRequest",Arrays.asList(1026L)).get("values")).get(1026L));
        ask(protocol,"writeRequest",map(1027L,true));
        equal(1,java.util.Collections.frequency(actions,"driverSeatHeat=3.0"));
        int before = actions.size();
        Map<?,?> bad = map(1027L,false, 1026L,2L, 1030L,3L, 1404L,1L, 1504L,999L);
        Map<?,?> errors = (Map<?,?>)ask(protocol,"writeRequest",bad).get("errors");
        for (Object id : bad.keySet()) equal(-6727L, errors.get(id));
        equal(before, actions.size());

        extras.put("syncOn",false);
        extras.put("driverSeatHeat",0);
        extras.put("ionOn",true);
        extras.put("pmWarningOn",true);
        E01ClimateSource.Snapshot next = new E01ClimateSource.Snapshot(22.0, 24.0, 6, true, true, 17, 32, 0.5, 7, extras);
        Map<?,?> updates=(Map<?,?>)message(protocol.update(next)).get("values");
        equal(false, updates.get(1524L));
        equal(0L, updates.get(1026L));
        equal(false, updates.get(1027L));
        equal(true, updates.get(1404L));
        equal(true, updates.get(1434L));
        equal(false, updates.get(1324L));
    }

    static E01ClimateSource.Snapshot airflowReading(List<Integer> modes, Integer mask) {
        Map<String,Object> extras = E01ClimateProtocol.map("ventModes", modes);
        if (mask != null) extras.put("ventMask", mask);
        return new E01ClimateSource.Snapshot(22.0, 24.0, 3, true, true, 17, 32, 0.5, 7, extras);
    }

    static void rearHeaterFirstReading() {
        Map<String,Object> extras = E01ClimateProtocol.map("rearDefrostSupported",true);
        E01ClimateSource.Snapshot waiting = new E01ClimateSource.Snapshot(22.0,24.0,3,true,true,17,32,0.5,7,extras);
        List<Double> writes = new ArrayList<>();
        E01ClimateProtocol protocol = new E01ClimateProtocol(waiting,(field,value) -> {
            equal("rearDefrost",field);
            return writes.add(value);
        });
        Map<?,?> config = (Map<?,?>)ask(protocol,"configRequest",null).get("values");
        Map<?,?> fields = characteristics((List<?>)config.get("accessories"));
        equal(false, ((Map<?,?>)fields.get(545L)).containsKey("initialValue"));
        equal(false, fields.containsKey(541L));
        equal(map(545L,-6727L), ask(protocol,"registerRequest",Arrays.asList(545L)).get("errors"));
        equal(map(545L,-6727L), ask(protocol,"writeRequest",map(545L,1L)).get("errors"));
        equal(true, writes.isEmpty());
        extras.put("rearDefrost", true);
        E01ClimateSource.Snapshot active = new E01ClimateSource.Snapshot(22.0,24.0,3,true,true,17,32,0.5,7,extras);
        equal(map(545L,1L), message(protocol.update(active)).get("values"));
        equal(map(545L,0L), ask(protocol,"writeRequest",map(545L,0L)).get("errors"));
        equal(Arrays.asList(0.0), writes);
        equal(map(545L,null), message(protocol.update(waiting)).get("values"));
        equal(map(545L,-6727L), ask(protocol,"writeRequest",map(545L,1L)).get("errors"));
        equal(Arrays.asList(0.0), writes);

        E01ClimateProtocol unsupported = new E01ClimateProtocol(reading(22.0,24.0,3,true,true),(field,value) -> false);
        Map<?,?> other = (Map<?,?>)ask(unsupported,"configRequest",null).get("values");
        equal(false, characteristics((List<?>)other.get("accessories")).containsKey(545L));
    }

    private static final long FACE = 573L, FEET = 578L, SCREEN = 583L;
    private static final List<Long> OUTLETS = Arrays.asList(FACE, FEET, SCREEN);
    private static final List<Integer> ALL_MODES = Arrays.asList(16, 4, 20, 1, 17, 5, 21);

    static Map<Object,Object> outletStates(int mask) {
        return map(FACE,(mask & 16) != 0, FEET,(mask & 4) != 0, SCREEN,(mask & 1) != 0);
    }

    static final class Airflow {
        final List<Integer> modes;
        final List<Integer> commands = new ArrayList<>();
        final E01ClimateProtocol protocol;
        boolean commandAccepted = true;

        Airflow(List<Integer> modes, Integer initial) {
            this.modes = modes;
            protocol = new E01ClimateProtocol(airflowReading(modes, initial), (field, value) -> {
                equal("ventMask", field);
                commands.add((int)value);
                return commandAccepted;
            });
        }

        Map<?,?> read() {
            return (Map<?,?>)ask(protocol, "readRequest", OUTLETS).get("values");
        }

        byte[] report(Integer mask) {
            return protocol.update(airflowReading(modes, mask));
        }

        Map<?,?> write(Map<?,?> changes) {
            return (Map<?,?>)ask(protocol, "writeRequest", changes).get("errors");
        }

        void expectWrite(Map<?,?> changes, long status) {
            Map<Object,Object> expected = map();
            for (Object id : changes.keySet()) expected.put(id, status);
            equal(expected, write(changes));
        }
    }

    static void airflowServices() {
        Airflow car = new Airflow(ALL_MODES, 20);
        List<?> accessories = (List<?>)((Map<?,?>)ask(car.protocol, "configRequest", null).get("values")).get("accessories");
        Map<?,?> fields = characteristics(accessories);
        Map<?,?> directions = map(570L,16L, 575L,4L, 580L,1L);
        List<Object> found = new ArrayList<>();
        for (Object item : accessories) {
            Map<?,?> accessory = (Map<?,?>)item;
            for (Object row : (List<?>)accessory.get("services")) {
                Map<?,?> service = (Map<?,?>)row;
                if (!Long.valueOf(0x11000006L).equals(service.get("type"))) continue;
                equal(0x01000001L, accessory.get("type"));
                long id = (Long)service.get("iid");
                equal(true, directions.containsKey(id));
                equal(false, found.contains(id));
                found.add(id);
                Map<?,?> controls = characteristics(Arrays.asList(map("services", Arrays.asList(service))));
                Map<?,?> combinations = (Map<?,?>)controls.get(id + 1);
                equal(0x31000025L, combinations.get("type"));
                equal(12L, combinations.get("format"));
                equal(false, combinations.get("writable"));
                equal(Arrays.asList(directions.get(id)), combinations.get("initialValue"));
                Map<?,?> index = (Map<?,?>)controls.get(id + 2);
                equal(0x30000038L, index.get("type"));
                equal(3L, index.get("format"));
                equal(false, index.get("writable"));
                equal(0L, index.get("initialValue"));
                Map<?,?> on = (Map<?,?>)controls.get(id + 3);
                equal(0x30000002L, on.get("type"));
                equal(0L, on.get("format"));
                equal(true, on.get("writable"));
                equal(outletStates(20).get(id + 3), on.get("initialValue"));
                Map<?,?> layout = (Map<?,?>)controls.get(id + 4);
                equal(0x36000065L, layout.get("type"));
                equal("seat_front", layout.get("initialValue"));
                car.expectWrite(map(id+1, Arrays.asList(4L), id+2, 0L, id+4, "seat_front_left"), -6727L);
            }
        }
        equal(3, found.size());
        for (long removed : new long[]{561,562,563,1414,1504}) {
            equal(null, fields.get(removed));
            car.expectWrite(map(removed,1L), -6727L);
        }
        car.expectWrite(map(FACE,1L), -6727L);
        car.expectWrite(map(FACE,"true", FEET,false), -6727L);
        equal(0, car.commands.size());
    }

    static void airflowReportsAndWrites() {
        for (int target : ALL_MODES) {
            // A complete write updates all three selections in one OEM request.
            int previous = target == 16 ? 4 : 16;
            Airflow car = new Airflow(ALL_MODES, previous);
            equal(outletStates(previous), ask(car.protocol, "registerRequest", OUTLETS).get("values"));
            car.expectWrite(outletStates(target), 0L);
            equal(Arrays.asList(target), car.commands);
            equal(outletStates(previous), car.read());
            Map<?,?> notification = (Map<?,?>)message(car.report(target)).get("values");
            for (long outlet : OUTLETS)
                if (!outletStates(previous).get(outlet).equals(outletStates(target).get(outlet)))
                    equal(outletStates(target).get(outlet), notification.get(outlet));
            equal(outletStates(target), car.read());
        }

        for (int i = 0; i < OUTLETS.size(); i++) {
            int mask = Arrays.asList(16,4,1).get(i);
            long outlet = OUTLETS.get(i);
            Airflow manual = new Airflow(ALL_MODES, mask);
            manual.expectWrite(map(outlet,false), -6727L);
            equal(0, manual.commands.size());
            equal(outletStates(mask), manual.read());
            Airflow auto = new Airflow(ALL_MODES, null);
            auto.expectWrite(map(outlet,true), 0L);
            equal(Arrays.asList(mask), auto.commands);
            auto.report(mask);
            equal(outletStates(mask), auto.read());
        }

        Airflow car = new Airflow(ALL_MODES, 16);
        car.expectWrite(map(FEET,true), 0L);
        car.report(16); // A stale poll between taps must not discard the first selection.
        car.expectWrite(map(SCREEN,true), 0L);
        equal(Arrays.asList(20,21), car.commands);
        equal(outletStates(16), car.read());
        car.report(21);
        equal(outletStates(21), car.read());
        car.expectWrite(outletStates(0), -6727L);
        equal(Arrays.asList(20,21), car.commands);
        car.protocol.update(null);
        car.expectWrite(map(SCREEN,false), -6727L);

        Airflow failure = new Airflow(ALL_MODES, 16);
        failure.commandAccepted = false;
        failure.expectWrite(map(FEET,true), -6727L);
        failure.commandAccepted = true;
        failure.expectWrite(map(SCREEN,true), 0L);
        equal(Arrays.asList(20,17), failure.commands);
    }

    static void restrictedAirflow() {
        // BX11 variants without face+windshield keep only the newly selected outlet.
        List<Integer> limited = Arrays.asList(16, 4, 20, 1, 5);
        for (int first : new int[]{16,20,1,5}) {
            boolean addScreen = (first & 16) != 0;
            Airflow car = new Airflow(limited, first);
            car.expectWrite(map(addScreen ? SCREEN : FACE,true), 0L);
            equal(Arrays.asList(addScreen ? 1 : 16), car.commands);
        }
        Airflow car = new Airflow(limited, 4);
        car.expectWrite(map(FACE,true, SCREEN,true), -6727L);
        equal(0, car.commands.size());
        car.expectWrite(map(FACE,true, FEET,false), 0L);
        equal(Arrays.asList(16), car.commands);

        // The ECU can include feet in a combination, but cannot select feet alone.
        Airflow partial = new Airflow(Arrays.asList(16,1,17,5), 1);
        List<?> accessories = (List<?>)((Map<?,?>)ask(partial.protocol,"configRequest",null).get("values")).get("accessories");
        Map<?,?> fields = characteristics(accessories);
        for (long id = 576; id <= 579; id++) {
            equal(null, fields.get(id));
            partial.expectWrite(map(id,true), -6727L);
        }
        equal(0, partial.commands.size());
    }

    public static void main(String[] args) {
        rearHeaterFirstReading();
        comfortProfile();
        airflowServices();
        airflowReportsAndWrites();
        restrictedAirflow();
        // Independent OPACK wire vectors: mixed-size signed ints, UTF-8 backref, wide lengths, recursive depth.
        equal(Arrays.asList(39L, 40L, -6727L, "A", "A"),
            E01ClimateOpack.decode(new byte[]{(byte)0xd5, 0x2f, 0x30, 40, 0x31, (byte)0xb9, (byte)0xe5, 0x41, 65, (byte)0xa2}));
        equal(Arrays.toString(new byte[]{(byte)0xe1, 0x41, 65, 1}), Arrays.toString(E01ClimateOpack.encode(map("A", true))));
        final List<String> writes = new ArrayList<String>();
        E01ClimateSource.Snapshot initial = reading(22.0, 23.0, 6, false, true);
        E01ClimateProtocol protocol = new E01ClimateProtocol(initial, (field, value) -> {
            writes.add(field + "=" + value);
            return value != 31.5;
        });
        Map<?,?> config = (Map<?,?>)ask(protocol, "configRequest", null).get("values");
        List<?> accessories = (List<?>)config.get("accessories");
        equal(3, accessories.size());
        List<?> pluginConfigs = (List<?>)protocol.info().get("pluginConfigs");
        equal(accessories, ((Map<?,?>)pluginConfigs.get(0)).get("accessories"));
        for (Object accessory : accessories) {
            Object id = ((Map<?,?>)accessory).get("iid");
            equal(false, Long.valueOf(4096).equals(id) || Long.valueOf(4352).equals(id));
        }
        // An iPhone retaining an older profile cannot read FM state or tune the car.
        equal(map(4117L, -6727L), ask(protocol, "registerRequest", Arrays.asList(4117L)).get("errors"));
        equal(map(4365L, -6735L), ask(protocol, "controlRequest", map(4365L, map("frequency", 99100L))).get("errors"));
        Map<?,?> described = characteristics(accessories);
        equal(22.0, ((Map<?,?>)described.get(520L)).get("initialValue"));
        equal(31.5, ((Map<?,?>)described.get(520L)).get("maximumValue"));
        equal(8L, ((Map<?,?>)described.get(525L)).get("maximumValue"));
        equal(false, ((Map<?,?>)described.get(514L)).get("writable"));
        for (long unsupported : new long[]{1524,516,517,521,526,530,535,538,561,562,571,573,578,583,1025,1316,1414,1504}) equal(null, described.get(unsupported));
        Map<?,?> registered = ask(protocol, "registerRequest", Arrays.asList(514L,515L,519L,520L,525L,533L,534L,9999L));
        equal(map(514L,true,515L,false,519L,true,520L,22.0,525L,6L,533L,true,534L,23.0), registered.get("values"));
        equal(map(9999L,-6727L), registered.get("errors"));
        Map<?,?> ack = ask(protocol, "writeRequest", map(520L,23.0,515L,true,525L,7L,533L,true,9999L,0L));
        equal(map(520L,0L,515L,0L,525L,0L,533L,-6727L,9999L,-6727L), ack.get("errors"));
        equal(Arrays.asList("driverC=23.0","acOn=1.0","fanLevel=7.0"), writes);
        ask(protocol, "writeRequest", map(520L,23.0));
        equal(3, writes.size());
        equal(map(520L,22.0), ask(protocol,"readRequest",Arrays.asList(520L)).get("values"));
        equal(map(520L,22.0,515L,false,525L,6L), message(protocol.update(initial)).get("values"));
        equal(null, protocol.update(initial));
        E01ClimateSource.Snapshot changed = reading(23.0,24.5,7,true,true);
        equal(map(520L,23.0,534L,24.5,515L,true,525L,7L), message(protocol.update(changed)).get("values"));
        equal(map(520L,-6727L),ask(protocol,"writeRequest",map(520L,31.5)).get("errors"));
        equal(map(520L,23.0), message(protocol.update(changed)).get("values"));
        int beforeBad = writes.size();
        equal(map(520L,-6727L,534L,-6727L,525L,-6727L,515L,-6727L), ask(protocol,"writeRequest",
            map(520L,Double.NaN,534L,25.25,525L,9L,515L,1L)).get("errors"));
        equal(beforeBad,writes.size());
        // No heat/AC alias: power is read-only, compressor is independently writable.
        equal(map(514L,-6727L,519L,-6727L),ask(protocol,"writeRequest",map(514L,false,519L,false)).get("errors"));
        equal(null, protocol.receive(new byte[E01ClimateOpack.MAX_PACKET + 1]));
        equal(null, protocol.receive(new byte[]{(byte)0xe1,(byte)0xa0,0}));
        byte[] nested = new byte[60];
        Arrays.fill(nested, (byte)0xd1);
        equal(null, protocol.receive(nested));
        byte[] truncated = {(byte)0x94,(byte)0xff,(byte)0xff,(byte)0xff,(byte)0xff};
        equal(null, protocol.receive(truncated));
        E01ClimateProtocol limited = new E01ClimateProtocol(reading(22.0,null,null,null,null), (f,v) -> false);
        equal(map(534L,-6727L,525L,-6727L,515L,-6727L),
            ask(limited, "readRequest", Arrays.asList(534L,525L,515L)).get("errors"));
        System.out.println("Climate OPACK, equipment, two-way changes, write failures and missing services passed.");
    }
}
