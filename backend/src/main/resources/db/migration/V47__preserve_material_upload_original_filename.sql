alter table material_upload_authorizations
    add column material_original_filename varchar(255);

update material_upload_authorizations upload_authorization
set material_original_filename = material.original_filename
from career_materials material
where material.id = upload_authorization.career_material_id;

alter table material_upload_authorizations
    alter column material_original_filename set not null;
