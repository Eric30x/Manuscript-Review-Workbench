"""Authenticated endpoints for the user's one-way team address book."""

from typing import Annotated, Any

from fastapi import APIRouter, Depends, HTTPException, Query, Response
from pydantic import BaseModel, ConfigDict, Field

from . import workflow
from .team_contacts import AccountTaken


router = APIRouter(prefix="/api/contacts", tags=["团队通讯录"])


class ExistingContact(BaseModel):
    model_config = ConfigDict(extra="forbid")
    member_id: str = Field(min_length=1, max_length=64)


class NewMember(BaseModel):
    model_config = ConfigDict(extra="forbid")
    account: str = Field(min_length=3, max_length=64, pattern=r"^[A-Za-z0-9+][A-Za-z0-9._+-]*$")
    name: str = Field(min_length=1, max_length=64)
    initial_password: str = Field(min_length=8, max_length=128)
    department: str = Field(default="", max_length=100)
    title: str = Field(default="", max_length=100)


def require_actor(role: workflow.Account) -> str:
    if role is None:
        raise HTTPException(401, "请先登录")
    return role


ContactActor = Annotated[str, Depends(require_actor)]


def team_members(actor_id: str) -> list[dict[str, str | bool]]:
    return [
        profile for member_id in workflow.team_contacts().contact_ids(actor_id)
        if (profile := workflow.contact_profile(member_id)) is not None
    ]


@router.get("")
def list_contacts(actor_id: ContactActor) -> dict[str, Any]:
    members = team_members(actor_id)
    return {"count": len(members), "members": members}


@router.get("/search")
def search_users(actor_id: ContactActor, keyword: Annotated[str, Query(min_length=1, max_length=64)]) -> dict[str, Any]:
    needle = keyword.strip().casefold()
    if not needle:
        return {"count": 0, "users": []}
    store = workflow.team_contacts()
    added = set(store.contact_ids(actor_id))
    candidates = store.search(needle)
    candidates.extend(
        member for member in workflow.demo_contact_profiles()
        if needle in str(member["account"]).casefold() or needle in str(member["name"]).casefold()
    )
    candidates.sort(key=lambda member: (member["account"] != needle, member["name"], member["account"]))
    users = [
        {**member, "is_self": member["id"] == actor_id, "is_added": member["id"] in added}
        for member in candidates[:50]
    ]
    return {"count": len(users), "users": users}


@router.post("")
def add_member(payload: ExistingContact | NewMember, actor_id: ContactActor, response: Response) -> dict[str, Any]:
    store = workflow.team_contacts()
    if isinstance(payload, ExistingContact):
        if payload.member_id == actor_id:
            raise HTTPException(409, "不能把自己加入团队通讯录")
        member = workflow.contact_profile(payload.member_id)
        if member is None:
            raise HTTPException(404, "找不到该成员")
        added = store.add(actor_id, payload.member_id)
    else:
        name = payload.name.strip()
        if not name:
            raise HTTPException(422, "请填写姓名")
        account = payload.account.casefold()
        if any(member["account"] == account for member in workflow.demo_contact_profiles(enabled_only=False)):
            raise HTTPException(409, "该登录账号已被使用")
        try:
            member = store.create_and_add(
                actor_id, account=account, name=name, initial_password=payload.initial_password,
                department=payload.department.strip(), title=payload.title.strip(),
            )
        except AccountTaken as exc:
            raise HTTPException(409, "该登录账号已被使用") from exc
        added = True
    if added:
        response.status_code = 201
    return {"added": added, "member": member}


@router.delete("/{member_id}")
def remove_member(member_id: str, actor_id: ContactActor) -> dict[str, bool]:
    return {"removed": workflow.team_contacts().remove(actor_id, member_id)}
