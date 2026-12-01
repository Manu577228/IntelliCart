import { useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowRight, CheckCircle2, Plus, Users, X } from "lucide-react";
import { accountApi, budgetPaise, money, paise, type AccountPreferences, type BillBreakdown, type GroupMember, type GroupShareInput, type ItemShareInput, type SharedGroup } from "./api";
import { useAccount } from "./account";
import { CardHeading, Empty, Feedback, PageHeading, Submit, values } from "./ui";
import { useWorkspace } from "./workspace";

export function SharedGroupsView() {
  const { key, householdId } = useWorkspace();
  const id = householdId!;
  const client = useQueryClient();
  const queryKey = [...key, "groups"];
  const groups = useQuery({ queryKey, queryFn: () => accountApi.groups(id) });
  const [selected, select] = useState<string>();
  const [groupName, setGroupName] = useState("");
  const create = useMutation({
    mutationFn: () => accountApi.createGroup(id, groupName.trim()),
    onSuccess: group => {
      client.setQueryData<SharedGroup[]>(queryKey, previous => [group, ...(previous ?? [])]);
      client.setQueryData([...queryKey, group.id], group);
      select(group.id);
      setGroupName("");
      void client.invalidateQueries({ queryKey, exact: true });
    }
  });
  const groupId = selected ?? groups.data?.[0]?.id;
  const detail = useQuery({
    queryKey: [...queryKey, groupId],
    queryFn: () => accountApi.group(id, groupId!),
    enabled: Boolean(groupId)
  });
  function update(group: SharedGroup) {
    client.setQueryData([...queryKey, group.id], group);
    void client.invalidateQueries({ queryKey, exact: true });
  }
  return <>
    <PageHeading title="Group orders" description="Keep shared meal groups and saved settlements within your household." />
    <section className="card page-card stack">
      <CardHeading title="Saved groups" />
      <form className="inline-form" onSubmit={event => {
        event.preventDefault();
        if (groupName.trim()) create.mutate();
      }}>
        <label>New group name<input value={groupName} onChange={event => setGroupName(event.target.value)} maxLength={120} required /></label>
        <Submit disabled={!groupName.trim()} busy={create.isPending}><Plus size={17} /> Create group</Submit>
      </form>
      <Feedback busy={groups.isPending} error={groups.error || create.error} />
      {groups.data && (groups.data.length ? <ul className="group-list" aria-label="Saved groups">
        {groups.data.map(group => <li key={group.id}><button className="button secondary" type="button"
          aria-pressed={group.id === groupId} onClick={() => select(group.id)}>
          <Users size={16} /> {group.name}
        </button></li>)}
      </ul> : <Empty>Create a group to save your shared meal expenses.</Empty>)}
    </section>
    {groupId && <Feedback busy={detail.isPending} error={detail.error} />}
    {detail.data && <GroupEditor group={detail.data} householdId={id} onUpdate={update} key={detail.data.id} />}
  </>;
}

type BillItem = { id: string; name: string; amount: string; excluded: string[] };
const newBillItem = (): BillItem => ({ id: crypto.randomUUID(), name: "", amount: "", excluded: [] });
type Payment = { included: boolean; paid: string; weight: number };
const defaultPayment = (index: number): Payment => ({ included: index < 20, paid: "0", weight: 1 });

function GroupEditor({ group, householdId, onUpdate }: { group: SharedGroup; householdId: string; onUpdate: (group: SharedGroup) => void }) {
  const [weighted, setWeighted] = useState(false);
  const [payments, setPayments] = useState<Record<string, Payment>>({});
  const [inputError, setInputError] = useState<Error>();
  const [hasBreakdown, setBreakdown] = useState(false);
  const [itemized, setItemized] = useState(false);
  const [billItems, setBillItems] = useState<BillItem[]>([]);
  const [editingName, setEditingName] = useState(false);
  const [name, setName] = useState(group.name);
  const rename = useMutation({
    mutationFn: () => accountApi.renameGroup(householdId, group.id, name.trim()),
    onSuccess: data => { onUpdate(data); setEditingName(false); }
  });
  const settle = useMutation({
    mutationFn: ({ totalPaise, members, breakdown, items }: {
      totalPaise: number; members: GroupShareInput[]; breakdown?: BillBreakdown; items?: ItemShareInput[];
    }) => accountApi.settle(householdId, group.id, totalPaise, members, breakdown, items),
    onSuccess: onUpdate
  });
  function payment(member: GroupMember, index: number) { return payments[member.userId] ?? defaultPayment(index); }
  function change(member: GroupMember, index: number, patch: Partial<Payment>) {
    setPayments(previous => ({ ...previous, [member.userId]: { ...(previous[member.userId] ?? defaultPayment(index)), ...patch } }));
  }
  function calculate(event: FormEvent<HTMLFormElement>) {
    const form = values(event);
    setInputError(undefined);
    settle.reset();
    try {
      const totalPaise = budgetPaise(String(form.get("total")));
      const members = group.members.flatMap((person, index) => {
        const cost = payment(person, index);
        return cost.included ? [{ userId: person.userId, paidPaise: paise(cost.paid), weight: weighted ? cost.weight : 1 }] : [];
      });
      if (members.length < 2 || members.length > 20) throw new Error("Choose between 2 and 20 participants.");
      if (members.reduce((total, item) => total + item.paidPaise, 0) !== totalPaise) throw new Error("Amounts paid must add up to the total bill.");
      const items = itemized ? billItems.map(item => {
        const name = item.name.trim();
        const shares = members.filter(member => !item.excluded.includes(member.userId))
          .map(member => ({ userId: member.userId, weight: member.weight }));
        if (!name || !shares.length) throw new Error("Give each item a name and choose at least one participant.");
        return { name, amountPaise: budgetPaise(item.amount), members: shares };
      }) : undefined;
      const itemSubtotal = items?.reduce((total, item) => total + item.amountPaise, 0);
      const breakdown = hasBreakdown ? {
        subtotalPaise: itemSubtotal ?? paise(String(form.get("subtotal"))),
        taxPaise: paise(String(form.get("tax"))),
        deliveryPaise: paise(String(form.get("delivery"))),
        discountPaise: paise(String(form.get("discount")))
      } : undefined;
      if (breakdown && breakdown.subtotalPaise + breakdown.taxPaise + breakdown.deliveryPaise - breakdown.discountPaise !== totalPaise) {
        throw new Error("Subtotal, tax, delivery and discount must add up to the total bill.");
      }
      if (items && (!items.length || itemSubtotal! > 10_000_000 || (!breakdown && itemSubtotal !== totalPaise))) {
        throw new Error("Items must add up to the subtotal. Include any tax, delivery or discount separately.");
      }
      settle.mutate({ totalPaise, members, breakdown, items });
    } catch (error) { setInputError(error as Error); }
  }
  const included = group.members.filter((member, index) => payment(member, index).included);
  return <>
    <div className="split-grid">
    <section className="card page-card stack">
      <div className="list-toolbar"><CardHeading title={group.name} description="Calculate and save the latest bill." />
        <button type="button" className="text-button" disabled={rename.isPending}
          onClick={() => { rename.reset(); setEditingName(current => !current); setName(group.name); }}>
          {editingName ? "Close rename" : "Rename group"}
        </button>
      </div>
      {editingName && <form className="inline-form" onSubmit={event => { event.preventDefault(); if (name.trim()) rename.mutate(); }}>
        <label>Group name<input value={name} onChange={event => setName(event.target.value)} maxLength={120} required /></label>
        <Submit disabled={!name.trim() || name.trim() === group.name} busy={rename.isPending}>Save name</Submit>
      </form>}
      <Feedback error={rename.error} />
      {group.members.length < 2 ? <Empty>Add another member in Household settings to save a split.</Empty> :
        <form className="stack" onSubmit={calculate}>
          <div className="inline-form">
            <label>Total bill (₹)<input name="total" inputMode="decimal" required /></label>
            <label>Split method<select value={weighted ? "weighted" : "equal"} onChange={event => setWeighted(event.target.value === "weighted")}>
              <option value="equal">Equal shares</option><option value="weighted">Weighted shares</option>
            </select></label>
          </div>
          <label className="check-label"><input type="checkbox" checked={itemized}
            onChange={event => { setItemized(event.target.checked); if (event.target.checked && !billItems.length) setBillItems([newBillItem()]); }} />
            Split individual items
          </label>
          <label className="check-label"><input type="checkbox" checked={hasBreakdown}
            onChange={event => setBreakdown(event.target.checked)} /> Record tax, delivery and discount</label>
          {hasBreakdown && <div className="form-grid">
            {!itemized && <label>Subtotal (₹)<input name="subtotal" inputMode="decimal" required /></label>}
            <label>Tax (₹)<input name="tax" inputMode="decimal" defaultValue="0" required /></label>
            <label>Delivery (₹)<input name="delivery" inputMode="decimal" defaultValue="0" required /></label>
            <label>Discount (₹)<input name="discount" inputMode="decimal" defaultValue="0" required /></label>
          </div>}
          <div className="group-participants" role="group" aria-label="Bill participants">
            {group.members.map((person, index) => {
              const cost = payment(person, index);
              return <div className={`member-row shared-member ${weighted ? "weighted" : ""}`} key={person.userId}>
                <label className="check-label"><input type="checkbox" checked={cost.included}
                  onChange={event => change(person, index, { included: event.target.checked })} /> {person.displayName}</label>
                <label>Paid (₹)<input value={cost.paid} onChange={event => change(person, index, { paid: event.target.value })}
                  aria-label={`${person.displayName} paid in rupees`} inputMode="decimal" disabled={!cost.included} required /></label>
                {weighted && <label>Weight<input aria-label={`${person.displayName} weight`} type="number" min="1" max="1000"
                  value={cost.weight} onChange={event => change(person, index, { weight: Number(event.target.value) })}
                  disabled={!cost.included} required /></label>}
              </div>;
            })}
          </div>
          {itemized && <BillItemsEditor items={billItems} people={included} update={setBillItems} />}
          <div className="submit-row"><Submit busy={settle.isPending}>Save settlement <ArrowRight size={17} /></Submit></div>
        </form>}
      <Feedback error={inputError || settle.error} />
      {settle.isSuccess && <div className="status-box status-success" role="status"><CheckCircle2 size={18} /> Settlement saved.</div>}
    </section>
    <section className="card page-card stack">
      <CardHeading title="Latest settlement"
        description={group.latestSettlement ? `Shared bill of ${money(group.latestSettlement.totalPaise)}` : "Saved shares and suggested repayments appear here."} />
      {group.latestSettlement ? <>
        {(group.latestSettlement.taxPaise > 0 || group.latestSettlement.deliveryPaise > 0 || group.latestSettlement.discountPaise > 0)
          && <dl className="summary"><div><dt>Subtotal</dt><dd>{money(group.latestSettlement.subtotalPaise)}</dd></div>
            <div><dt>Tax</dt><dd>{money(group.latestSettlement.taxPaise)}</dd></div>
            <div><dt>Delivery</dt><dd>{money(group.latestSettlement.deliveryPaise)}</dd></div>
            <div><dt>Discount</dt><dd>−{money(group.latestSettlement.discountPaise)}</dd></div>
          </dl>}
        <ul className="line-items">{group.latestSettlement.shares.map(member =>
          <li key={member.userId}><div><strong>{member.name}</strong><small>Paid {money(member.paidPaise)}</small></div>
            <div><strong>Owes {money(member.owedPaise)}</strong>{member.itemPaise != null && <small>
              Items {money(member.itemPaise)} · Tax {money(member.taxPaise ?? 0)} · Delivery {money(member.deliveryPaise ?? 0)} · Discount {money(member.discountPaise ?? 0)}
            </small>}</div></li>)}
        </ul>
        {group.latestSettlement.items?.length > 0 && <div className="stack">
          <CardHeading title="Item shares" />
          <ul className="line-items">{group.latestSettlement.items.map((item, index) => <li key={`${item.name}-${index}`}>
            <div><strong>{item.name}</strong><small>{item.members.map(member => `${member.name} ${money(member.owedPaise)}`).join(" · ")}</small></div>
            <strong>{money(item.amountPaise)}</strong>
          </li>)}</ul>
        </div>}
        {group.latestSettlement.settlements.length ? <ul className="line-items">{group.latestSettlement.settlements.map(settlement =>
          <li key={`${settlement.payerId}-${settlement.payeeId}`}><span>{settlement.from} → {settlement.to}</span><strong>{money(settlement.amountPaise)}</strong></li>)}
        </ul> : <div className="status-box status-success"><CheckCircle2 size={18} /> Everyone’s payments match their shares.</div>}
      </> : <Empty>No settlement has been saved yet.</Empty>}
    </section>
    </div>
    <GroupPreferences group={group} householdId={householdId} onUpdate={onUpdate} />
  </>;
}

function BillItemsEditor({ items, people, update }: { items: BillItem[]; people: GroupMember[]; update: (items: BillItem[]) => void }) {
  function change(id: string, patch: Partial<BillItem>) {
    update(items.map(item => item.id === id ? { ...item, ...patch } : item));
  }
  return <fieldset className="stack group-items">
    <legend>Bill items</legend>
    {items.map((item, index) => <div className="stack" key={item.id}>
      <div className="inline-form">
        <label>Item {index + 1} name<input value={item.name} maxLength={120} required
          onChange={event => change(item.id, { name: event.target.value })} /></label>
        <label>Item {index + 1} amount (₹)<input value={item.amount} inputMode="decimal" required
          onChange={event => change(item.id, { amount: event.target.value })} /></label>
        <button className="icon-button" type="button" disabled={items.length === 1} aria-label={`Remove item ${index + 1}`}
          onClick={() => update(items.filter(candidate => candidate.id !== item.id))}><X size={17} /></button>
      </div>
      <div className="submit-row" role="group" aria-label={`Item ${index + 1} participants`}>
        {people.map(person => <label className="check-label" key={person.userId}><input type="checkbox"
          checked={!item.excluded.includes(person.userId)} onChange={event => change(item.id, { excluded: event.target.checked
            ? item.excluded.filter(id => id !== person.userId) : [...item.excluded, person.userId] })} /> {person.displayName}</label>)}
      </div>
    </div>)}
    <div className="submit-row"><button className="button secondary" type="button" disabled={items.length >= 30}
      onClick={() => update([...items, newBillItem()])}><Plus size={16} /> Add bill item</button></div>
  </fieldset>;
}

function GroupPreferences({ group, householdId, onUpdate }: { group: SharedGroup; householdId: string; onUpdate: (group: SharedGroup) => void }) {
  const userId = useAccount()?.session?.user?.id;
  const preferences = group.mealPreferences ?? [];
  const mine = preferences.find(person => person.userId === userId);
  const [error, setError] = useState<Error>();
  const save = useMutation({ mutationFn: (input: AccountPreferences) => accountApi.saveGroupPreferences(householdId, group.id, input), onSuccess: onUpdate });
  const remove = useMutation({ mutationFn: () => accountApi.removeGroupPreferences(householdId, group.id), onSuccess: onUpdate });
  function submit(event: FormEvent<HTMLFormElement>) {
    const form = values(event);
    setError(undefined);
    const allergens = [...new Set(String(form.get("allergens")).split(",").map(name => name.trim().toLowerCase()).filter(Boolean))];
    if (allergens.length > 16 || allergens.some(name => name.length > 32)) {
      setError(new Error("Enter up to 16 allergens with at most 32 characters each."));
      return;
    }
    const prep = String(form.get("prep"));
    save.mutate({ vegetarian: form.get("vegetarian") === "on", excludedAllergens: allergens, maxPrepMinutes: prep ? Number(prep) : null });
  }
  return <section className="card page-card stack">
    <CardHeading title="Shared meal preferences" description="These choices are visible to members of this household who open the group." />
    {preferences.length > 0 && <ul className="line-items">{preferences.map(person => <li key={person.userId}>
      <div><strong>{person.displayName}</strong><small>{[person.vegetarian ? "Vegetarian" : "", person.excludedAllergens.length ? `Exclude ${person.excludedAllergens.join(", ")}` : "",
        person.maxPrepMinutes != null ? `Up to ${person.maxPrepMinutes} min prep` : ""].filter(Boolean).join(" · ") || "No restrictions specified"}</small></div>
    </li>)}</ul>}
    <form className="stack" key={JSON.stringify(mine ?? null)} onSubmit={submit}>
      <label className="check-label"><input type="checkbox" name="vegetarian" defaultChecked={mine?.vegetarian} /> Prefer vegetarian meals</label>
      <div className="inline-form">
        <label>Group allergens to exclude<input name="allergens" defaultValue={mine?.excludedAllergens.join(", ")} maxLength={542} /></label>
        <label>Group prep limit (minutes)<input name="prep" type="number" min="5" max="120" defaultValue={mine?.maxPrepMinutes ?? undefined} /></label>
        <Submit busy={save.isPending} disabled={remove.isPending}>Share my preferences</Submit>
        {mine && <Submit secondary disabled={save.isPending} busy={remove.isPending} onClick={() => remove.mutate()}>Remove my preferences</Submit>}
      </div>
    </form>
    <Feedback error={error || save.error || remove.error} />
  </section>;
}
