package kz.rm.inventory;

import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.inventory.dto.StockBalanceDto;
import kz.rm.inventory.dto.StockTransferDetailDto;
import kz.rm.inventory.dto.InventoryMovementSearch;
import kz.rm.inventory.dto.InventoryMovementDto;
import kz.rm.inventory.dto.InventoryReservationEventDto;
import kz.rm.inventory.dto.InventoryStocktakeDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Protected and bounded read model for physical movements and reservation events.
 * Account, membership and selected-tenant authorization are fenced before SQL.
 * Historic null actors are deliberately reported as unknown.
 */
@Service
class InventoryHistoryQueryService {
    private final TenantAuthorization authorization;
    private final JdbcTemplate jdbc;
    private final InventoryStocktakeService stocktakes;
    InventoryHistoryQueryService(TenantAuthorization authorization,JdbcTemplate jdbc,
                                 InventoryStocktakeService stocktakes) {
        this.authorization=authorization;this.jdbc=jdbc;this.stocktakes=stocktakes;
    }

    private void admit(UUID actor,UUID tenant) {
        authorization.requireForCommand(actor,tenant,DomainPermission.INVENTORY_STOCK_READ);
    }

    @Transactional
    List<kz.rm.inventory.dto.InventoryStocktakeSummary> stocktakes(UUID actor,UUID tenant,UUID location,
            kz.rm.inventory.dto.InventoryStocktakeSummary.Status status,int page,int size){
        admit(actor,tenant);
        page(page,size);
        var predicate=new StringBuilder(" WHERE tenant_id=?");
        var args=new ArrayList<Object>();args.add(tenant);
        if(location!=null){predicate.append(" AND location_id=?");args.add(location);}
        if(status!=null){predicate.append(" AND status=?");args.add(status.name());}
        args.add(size);args.add((long)page*size);
        return jdbc.query("""
            SELECT id,location_id,status,started_at,posted_at,cancelled_at,row_version
            FROM crm.inv_stocktake
            """+predicate+" ORDER BY started_at DESC,id DESC LIMIT ? OFFSET ?",(rs,n)->{
                Timestamp posted=rs.getTimestamp(5),cancelled=rs.getTimestamp(6);
                return new kz.rm.inventory.dto.InventoryStocktakeSummary(rs.getObject(1,UUID.class),
                    rs.getObject(2,UUID.class),kz.rm.inventory.dto.InventoryStocktakeSummary.Status.valueOf(rs.getString(3)),
                    rs.getTimestamp(4).toInstant(),posted==null?null:posted.toInstant(),
                    cancelled==null?null:cancelled.toInstant(),rs.getLong(7));
            },args.toArray());
    }

    @Transactional
    InventoryStocktakeDto stocktake(UUID actor,UUID tenant,UUID stocktakeId) {
        admit(actor,tenant);
        return stocktakes.details(tenant,stocktakeId);
    }

    @Transactional
    StockBalanceDto getPosition(UUID actor,UUID tenant,UUID location,UUID item) {
        admit(actor,tenant);
        if(location==null || item==null)
            throw new IllegalArgumentException("Warehouse/SKU required");
        return jdbc.query("""
                SELECT tenant_id,location_id,item_id,on_hand,reserved,row_version
                FROM crm.inv_stock_balance
                WHERE tenant_id=? AND location_id=? AND item_id=?
                """,rs->{
                    if(!rs.next())throw new IllegalArgumentException("Position not found in tenant");
                    BigDecimal hand=rs.getBigDecimal(4),reserved=rs.getBigDecimal(5);
                    return new StockBalanceDto(rs.getObject(1,UUID.class),
                            rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                            hand,reserved,hand.subtract(reserved),rs.getLong(6));
                },tenant,location,item);
    }

    @Transactional
    Page<InventoryMovementDto> searchMovements(UUID actor,UUID tenant,InventoryMovementSearch search,
                                      int page,int size) {
        admit(actor,tenant);
        page(page,size);
        InventoryMovementSearch f=search==null?new InventoryMovementSearch(null,null,null,null,null):search;
        if(f.from()!=null && f.before()!=null && !f.from().isBefore(f.before()))
            throw new IllegalArgumentException("Movement interval must be half-open and increasing");
        if(f.reasonCode()!=null && (f.reasonCode().isBlank() ||
                f.reasonCode().length()>64 || !f.reasonCode().matches("[A-Z_]+")))
            throw new IllegalArgumentException("Invalid reason code");
        StringBuilder predicate=new StringBuilder(" WHERE tenant_id=?");
        List<Object> args=new ArrayList<>();args.add(tenant);
        if(f.locationId()!=null){predicate.append(" AND location_id=?");args.add(f.locationId());}
        if(f.itemId()!=null){predicate.append(" AND item_id=?");args.add(f.itemId());}
        if(f.reasonCode()!=null){predicate.append(" AND reason_code=?");args.add(f.reasonCode());}
        if(f.from()!=null){predicate.append(" AND recorded_at>=?");args.add(Timestamp.from(f.from()));}
        if(f.before()!=null){predicate.append(" AND recorded_at<?");args.add(Timestamp.from(f.before()));}
        Long total=jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement"+
                predicate,Long.class,args.toArray());
        var paged=new ArrayList<>(args);paged.add(size);paged.add((long)page*size);
        var rows=jdbc.query("""
                SELECT id,tenant_id,location_id,item_id,delta_quantity,balance_before,
                       balance_after,movement_kind,reason_code,business_reason_code,
                       actor_user_id,source_type,source_id,reservation_id,recorded_at
                FROM crm.inv_stock_movement
                """+predicate+"""
                 ORDER BY recorded_at DESC,id DESC LIMIT ? OFFSET ?
                """,(rs,n)->new InventoryMovementDto(rs.getObject(1,UUID.class),
                  rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                  rs.getObject(4,UUID.class),rs.getBigDecimal(5),rs.getBigDecimal(6),
                  rs.getBigDecimal(7),rs.getString(8),rs.getString(9),rs.getString(10),
                  rs.getObject(11,UUID.class),rs.getString(12),
                  rs.getObject(13,UUID.class),rs.getObject(14,UUID.class),
                  rs.getTimestamp(15).toInstant()),paged.toArray());
        return new PageImpl<>(rows,PageRequest.of(page,size),total==null?0:total);
    }

    @Transactional
    Page<InventoryReservationEventDto> reservationHistory(UUID actor,UUID tenant,UUID reservationId,
                                               int page,int size) {
        admit(actor,tenant);
        page(page,size);
        if(reservationId==null)throw new IllegalArgumentException("Reservation required");
        Long total=jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_reservation_event
                WHERE tenant_id=? AND reservation_id=?
                """,Long.class,tenant,reservationId);
        var rows=jdbc.query("""
                SELECT e.id,e.reservation_id,e.event_type,e.actor_user_id,e.occurred_at
                FROM crm.inv_reservation_event e
                WHERE e.tenant_id=? AND e.reservation_id=?
                ORDER BY e.occurred_at DESC,e.id DESC LIMIT ? OFFSET ?
                """,(rs,n)->new InventoryReservationEventDto(rs.getObject(1,UUID.class),
                  rs.getObject(2,UUID.class),rs.getString(3),
                  rs.getObject(4,UUID.class),rs.getTimestamp(5).toInstant()),
                  tenant,reservationId,size,(long)page*size);
        return new PageImpl<>(rows,PageRequest.of(page,size),total==null?0:total);
    }

    @Transactional
    InventoryMovementDto receipt(UUID actor,UUID tenant,UUID id) {
        admit(actor,tenant);
        return jdbc.query("""
            SELECT id,tenant_id,location_id,item_id,delta_quantity,balance_before,
                   balance_after,movement_kind,reason_code,business_reason_code,
                   actor_user_id,source_type,source_id,reservation_id,recorded_at
            FROM crm.inv_stock_movement WHERE tenant_id=? AND id=? AND reason_code='RECEIPT'
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Receipt not found in tenant");
                return new InventoryMovementDto(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),rs.getBigDecimal(5),
                    rs.getBigDecimal(6),rs.getBigDecimal(7),rs.getString(8),rs.getString(9),rs.getString(10),
                    rs.getObject(11,UUID.class),rs.getString(12),rs.getObject(13,UUID.class),
                    rs.getObject(14,UUID.class),rs.getTimestamp(15).toInstant());
            },tenant,id);
    }

    @Transactional
    Page<kz.rm.inventory.dto.StockTransferDto> transfers(UUID actor,UUID tenant,UUID location,UUID item,
            Instant from,Instant before,int page,int size) {
        admit(actor,tenant);
        page(page,size);
        if(from!=null&&before!=null&&!from.isBefore(before))
            throw new IllegalArgumentException("Transfer interval must be half-open and increasing");
        StringBuilder predicate=new StringBuilder(" WHERE tenant_id=?");
        List<Object> args=new ArrayList<>();args.add(tenant);
        if(location!=null){predicate.append(" AND (source_location_id=? OR target_location_id=?)");args.add(location);args.add(location);}
        if(item!=null){predicate.append(" AND item_id=?");args.add(item);}
        if(from!=null){predicate.append(" AND posted_at>=?");args.add(Timestamp.from(from));}
        if(before!=null){predicate.append(" AND posted_at<?");args.add(Timestamp.from(before));}
        long total=jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_transfer"+predicate,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var rows=jdbc.query("""
            SELECT id,tenant_id,source_location_id,target_location_id,item_id,quantity,posted_by,posted_at
            FROM crm.inv_stock_transfer
            """+predicate+" ORDER BY posted_at DESC,id DESC LIMIT ? OFFSET ?",
            (rs,n)->mapTransfer(rs),args.toArray());
        return new PageImpl<>(rows,PageRequest.of(page,size),total);
    }

    @Transactional
    StockTransferDetailDto transfer(UUID actor,UUID tenant,UUID id) {
        admit(actor,tenant);
        var header=jdbc.query("""
            SELECT id,tenant_id,source_location_id,target_location_id,item_id,quantity,posted_by,posted_at
            FROM crm.inv_stock_transfer WHERE tenant_id=? AND id=?
            """,rs->{
                if(!rs.next())throw new IllegalArgumentException("Transfer not found in tenant");
                return mapTransfer(rs);
            },tenant,id);
        // Immutable journal; a third row is enough to reject unexpected cardinality.
        var legs=jdbc.query("""
            SELECT id,tenant_id,location_id,item_id,delta_quantity,balance_before,
                   balance_after,movement_kind,reason_code,business_reason_code,
                   actor_user_id,source_type,source_id,reservation_id,recorded_at
            FROM crm.inv_stock_movement
            WHERE tenant_id=? AND source_type='TRANSFER' AND source_id=?
            ORDER BY id LIMIT 3
            """,(rs,n)->new InventoryMovementDto(rs.getObject(1,UUID.class),
                  rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                  rs.getObject(4,UUID.class),rs.getBigDecimal(5),rs.getBigDecimal(6),
                  rs.getBigDecimal(7),rs.getString(8),rs.getString(9),rs.getString(10),
                  rs.getObject(11,UUID.class),rs.getString(12),
                  rs.getObject(13,UUID.class),rs.getObject(14,UUID.class),
                  rs.getTimestamp(15).toInstant()),tenant,id);
        return qualifyTransferJournal(header,legs);
    }

    // Pure validation is shared by the real SQL read path and the corruption oracle.
    static StockTransferDetailDto qualifyTransferJournal(kz.rm.inventory.dto.StockTransferDto header,
            List<InventoryMovementDto> legs) {
        if(header==null || legs==null || legs.size()!=2 || legs.stream().anyMatch(java.util.Objects::isNull)
                || legs.get(0).id()==null || legs.get(0).id().equals(legs.get(1).id()) || legs.get(1).id()==null)
            throw new IllegalStateException("Invalid transfer journal evidence");
        var out=legs.stream().filter(l->"TRANSFER_OUT".equals(l.reasonCode())).findFirst().orElse(null);
        var in=legs.stream().filter(l->"TRANSFER_IN".equals(l.reasonCode())).findFirst().orElse(null);
        if(header.id()==null || header.tenantId()==null || header.itemId()==null
                || header.sourceLocationId()==null || header.targetLocationId()==null
                || header.quantity()==null || header.quantity().signum()<=0
                || header.sourceLocationId().equals(header.targetLocationId())
                || !validTransferLeg(header,out,header.sourceLocationId(),header.quantity().negate())
                || !validTransferLeg(header,in,header.targetLocationId(),header.quantity()))
            throw new IllegalStateException("Invalid transfer journal evidence");
        return StockTransferDetailDto.of(header,out,in);
    }

    private static boolean validTransferLeg(kz.rm.inventory.dto.StockTransferDto header,
            InventoryMovementDto leg,UUID location,BigDecimal expectedDelta) {
        return leg!=null && header.tenantId().equals(leg.tenantId())
                && header.id().equals(leg.sourceId()) && "TRANSFER".equals(leg.sourceType())
                && header.itemId().equals(leg.itemId()) && location.equals(leg.locationId())
                && java.util.Objects.equals(header.postedBy(),leg.actorUserId())
                && leg.reservationId()==null
                && leg.delta()!=null && leg.delta().compareTo(expectedDelta)==0
                && leg.beforeQuantity()!=null && leg.afterQuantity()!=null
                && leg.beforeQuantity().signum()>=0 && leg.afterQuantity().signum()>=0
                && leg.beforeQuantity().add(leg.delta()).compareTo(leg.afterQuantity())==0;
    }

    private static kz.rm.inventory.dto.StockTransferDto mapTransfer(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new kz.rm.inventory.dto.StockTransferDto(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
            rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),rs.getObject(5,UUID.class),
            rs.getBigDecimal(6),rs.getObject(7,UUID.class),rs.getTimestamp(8).toInstant());
    }

    @Transactional
    Page<AuthenticatedInventoryQueries.ReservationView> reservations(UUID actor,UUID tenant,UUID location,UUID item,
            UUID order,InventoryReservationService.State state,int page,int size) {
        admit(actor,tenant);
        page(page,size);
        StringBuilder predicate=new StringBuilder(" WHERE tenant_id=?");
        List<Object> args=new ArrayList<>();args.add(tenant);
        if(location!=null){predicate.append(" AND location_id=?");args.add(location);}
        if(item!=null){predicate.append(" AND item_id=?");args.add(item);}
        if(order!=null){predicate.append(" AND order_id=?");args.add(order);}
        if(state!=null){predicate.append(" AND state=?");args.add(state.name());}
        long total=jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_reservation"+predicate,Long.class,args.toArray());
        args.add(size);args.add((long)page*size);
        var rows=jdbc.query(RESERVATION_COLUMNS+predicate+" ORDER BY updated_at DESC,id DESC LIMIT ? OFFSET ?",
            (rs,n)->mapReservation(rs),args.toArray());
        return new PageImpl<>(rows,PageRequest.of(page,size),total);
    }

    @Transactional
    AuthenticatedInventoryQueries.ReservationView reservation(UUID actor,UUID tenant,UUID id) {
        admit(actor,tenant);
        return jdbc.query(RESERVATION_COLUMNS+" WHERE tenant_id=? AND id=?",rs->{
            if(!rs.next())throw new IllegalArgumentException("Reservation not found in tenant");
            return mapReservation(rs);
        },tenant,id);
    }

    private static final String RESERVATION_COLUMNS="""
        SELECT id,tenant_id,order_id,order_line_id,location_id,item_id,quantity,state,created_at,updated_at
        FROM crm.inv_stock_reservation
        """;

    private static AuthenticatedInventoryQueries.ReservationView mapReservation(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AuthenticatedInventoryQueries.ReservationView(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
            rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),rs.getObject(5,UUID.class),rs.getObject(6,UUID.class),
            rs.getBigDecimal(7),InventoryReservationService.State.valueOf(rs.getString(8)),
            rs.getTimestamp(9).toInstant(),rs.getTimestamp(10).toInstant());
    }

    private static void page(int page,int size) {
        if(page<0 || size<1 || size>100)
            throw new IllegalArgumentException("Page must be >=0 and size 1..100");
    }
}
