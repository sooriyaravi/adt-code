package com.arrowdatatech.adt_production_report.payroll;
import org.junit.jupiter.api.Test;
import java.util.Base64;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
class BankAccountCryptoTest {
    @Test void encryptionRoundTripAndTamperProtection() {
        byte[] key=new byte[32]; UUID employee=UUID.randomUUID(); String account="000123456789";
        String first=BankAccountCrypto.encrypt(account,key,employee),second=BankAccountCrypto.encrypt(account,key,employee);
        assertNotEquals(first,second); assertFalse(first.contains(account));
        assertEquals(account,BankAccountCrypto.decrypt(first,key,employee));
        assertThrows(IllegalStateException.class,()->BankAccountCrypto.decrypt(first,key,UUID.randomUUID()));
        byte[] wrong=new byte[32]; wrong[0]=1;
        assertThrows(IllegalStateException.class,()->BankAccountCrypto.decrypt(first,wrong,employee));
        String[] parts=first.split(":");byte[] c=Base64.getDecoder().decode(parts[2]);c[0]^=1;
        String corrupted=parts[0]+":"+parts[1]+":"+Base64.getEncoder().encodeToString(c);
        assertThrows(IllegalStateException.class,()->BankAccountCrypto.decrypt(corrupted,key,employee));
    }
    @Test void rejectsBadKeys(){assertThrows(IllegalArgumentException.class,()->BankAccountCrypto.key(""));assertThrows(IllegalArgumentException.class,()->BankAccountCrypto.key("bad!"));assertArrayEquals(new byte[32],BankAccountCrypto.key(Base64.getEncoder().encodeToString(new byte[32])));}
}
