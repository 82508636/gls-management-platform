package pt.glsmanagement.platform.shipment;

import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CustomerRecipientPreferences {
    record Update(@NotBlank @Size(max=200) String designation,@NotBlank @Size(max=500) String address,
                  @NotBlank @Size(max=20) String postalCode,@NotBlank @Size(max=120) String locality,
                  @NotBlank @Pattern(regexp="[A-Za-z]{2}") String country,boolean hidden,@Min(0) long revision) {}
    record Preference(String sourceKey,String designation,String address,String postalCode,String locality,String country,boolean hidden,long revision) {}
    private final JdbcTemplate db;
    CustomerRecipientPreferences(JdbcTemplate db){this.db=db;}
    static String key(List<String> values){
        try{var digest=MessageDigest.getInstance("SHA-256");for(var value:values){var bytes=value.getBytes(StandardCharsets.UTF_8);digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);}return HexFormat.of().formatHex(digest.digest());}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    List<CustomerRecipientResponse> merge(UUID customerId,List<CustomerRecipientResponse> original,boolean includeHidden){
        var rows=db.query("select source_key,designation,address,postal_code,locality,country,hidden,revision from customer_recipient_preferences where customer_id=?",
            (rs,i)->new Preference(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getBoolean(7),rs.getLong(8)),customerId);
        var byKey=new HashMap<String,Preference>();rows.forEach(row->byKey.put(row.sourceKey(),row));
        return original.stream().map(row->{var p=byKey.get(row.sourceKey());return p==null?row:new CustomerRecipientResponse(row.code(),p.designation(),p.address(),p.postalCode(),p.locality(),p.country(),row.lastUsed(),row.sourceKey(),p.hidden(),p.revision());}).filter(row->includeHidden||!row.hidden()).toList();
    }
    @Transactional void save(UUID customerId,String sourceKey,Update value,String actor){
        int changed=value.revision()==0?db.update("insert into customer_recipient_preferences(customer_id,source_key,designation,address,postal_code,locality,country,hidden,updated_by) values(?,?,?,?,?,?,?,?,?) on conflict do nothing",customerId,sourceKey,value.designation().trim(),value.address().trim(),value.postalCode().trim(),value.locality().trim(),value.country().toUpperCase(Locale.ROOT),value.hidden(),actor)
        :db.update("update customer_recipient_preferences set designation=?,address=?,postal_code=?,locality=?,country=?,hidden=?,revision=revision+1,updated_at=now(),updated_by=? where customer_id=? and source_key=? and revision=?",value.designation().trim(),value.address().trim(),value.postalCode().trim(),value.locality().trim(),value.country().toUpperCase(Locale.ROOT),value.hidden(),actor,customerId,sourceKey,value.revision());
        if(changed!=1)throw ShipmentException.conflict("A morada foi alterada por outro utilizador. Atualize a lista.");
    }
}
