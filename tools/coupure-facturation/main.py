# Coupure automatique de la facturation de Tessera si le budget est dépassé.
import base64, json, os
import functions_framework
from google.cloud import billing_v1

PROJET = "projects/tessera-7188f"

@functions_framework.cloud_event
def stop_billing(event):
    msg = json.loads(base64.b64decode(event.data["message"]["data"]).decode("utf-8"))
    cout = float(msg.get("costAmount", 0))
    budget = float(msg.get("budgetAmount", 0))
    if budget <= 0 or cout < budget:
        print(f"Budget respecte : {cout} / {budget}")
        return
    client = billing_v1.CloudBillingClient()
    info = client.get_project_billing_info(name=PROJET)
    if not info.billing_enabled:
        print("Facturation deja coupee")
        return
    if os.environ.get("SIMULATION", "1") == "1":
        print(f"SIMULATION : la facturation serait coupee ({cout} >= {budget})")
        return
    client.update_project_billing_info(
        name=PROJET,
        project_billing_info=billing_v1.ProjectBillingInfo(billing_account_name=""),
    )
    print(f"FACTURATION COUPEE ({cout} >= {budget})")
